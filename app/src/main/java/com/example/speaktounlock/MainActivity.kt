package com.example.speaktounlock

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** Setup screen: permissions, which apps to lock, and which document to read from. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var statusView: TextView
    private lateinit var orderBtn: Button
    private var importing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(text("Speak to Unlock", 26f, bold = true))
        root.addView(text("Locked apps open only after you read an excerpt from your document aloud. Then they stay open for 12 hours.", 15f))

        statusView = text("", 15f).apply { setPadding(0, dp(16), 0, dp(8)) }
        root.addView(statusView)

        root.addView(text("Your document", 18f, bold = true))
        root.addView(button("Choose document (PDF, Word, EPUB, TXT)") { pickDocument() })
        orderBtn = button("") { toggleOrder() }
        root.addView(orderBtn)
        root.addView(button("Restart from the beginning") {
            prefs.excerptIndex = 0
            refreshStatus()
        })

        root.addView(text("Your apps", 18f, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        root.addView(button("Choose apps to lock") { chooseApps() })

        root.addView(text("Setup (do these once)", 18f, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        root.addView(button("1. Turn on Accessibility") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            Toast.makeText(this, "Find 'Speak to Unlock' and switch it on", Toast.LENGTH_LONG).show()
        })
        root.addView(button("If greyed out: App info > menu > Allow restricted settings") { openAppInfo() })
        root.addView(button("2. Allow display over other apps") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })
        root.addView(button("3. Allow microphone") {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
        })
        root.addView(button("4. Turn off battery limits") {
            startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
            Toast.makeText(this, "Set Speak to Unlock to 'Don't optimise' / 'Unrestricted'", Toast.LENGTH_LONG).show()
        })

        root.addView(text("Testing", 18f, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        root.addView(button("Preview lock screen") {
            startActivity(Intent(this, LockActivity::class.java))
        })
        root.addView(button("Lock apps again now") {
            prefs.unlockedUntil = 0L
            refreshStatus()
        })
    }

    override fun onResume() {
        super.onResume()
        refreshStatus()
    }

    // ---------------- document ----------------

    private fun pickDocument() {
        if (importing) return
        val mimes = arrayOf(
            "application/pdf",
            "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
            "application/epub+zip",
            "text/plain"
        )
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT)
            .addCategory(Intent.CATEGORY_OPENABLE)
            .setType("*/*")
            .putExtra(Intent.EXTRA_MIME_TYPES, mimes)
        startActivityForResult(intent, REQ_DOC)
    }

    @Deprecated("Simple result handling is enough here")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != REQ_DOC || resultCode != RESULT_OK) return
        val uri = data?.data ?: return
        importing = true
        statusView.text = "Reading your document... big PDFs can take a minute."
        val main = Handler(Looper.getMainLooper())
        val app = applicationContext
        Thread {
            var message: String
            try {
                val n = DocRepo.import(app, uri)
                message = "Done. Cut your document into $n excerpts."
            } catch (e: DocRepo.ImportException) {
                message = e.message ?: "Could not read that file."
            } catch (e: Throwable) {
                message = "Could not read that file (${e.javaClass.simpleName})."
            }
            main.post {
                importing = false
                refreshStatus()
                AlertDialog.Builder(this).setMessage(message).setPositiveButton("OK", null).show()
            }
        }.start()
    }

    private fun toggleOrder() {
        prefs.randomOrder = !prefs.randomOrder
        refreshStatus()
    }

    // ---------------- status ----------------

    private fun refreshStatus() {
        if (importing) return
        fun tick(ok: Boolean) = if (ok) "ON " else "OFF"
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val unlock = if (prefs.isUnlocked())
            "Apps unlocked until " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(Date(prefs.unlockedUntil))
        else "Apps are LOCKED"
        val doc = if (prefs.excerptCount > 0)
            "Document: ${prefs.docName}\n${prefs.excerptCount} excerpts, next is number ${prefs.excerptIndex % prefs.excerptCount + 1}"
        else "Document: none chosen yet (sample text is used)"
        statusView.text = buildString {
            appendLine(doc)
            appendLine("Accessibility: ${tick(accessibilityOn())}")
            appendLine("Display over apps: ${tick(Settings.canDrawOverlays(this@MainActivity))}")
            appendLine("Microphone: ${tick(mic)}")
            appendLine("Locked apps chosen: ${prefs.lockedApps.size}")
            append(unlock)
        }
        orderBtn.text = if (prefs.randomOrder) "Order: random (tap to read in order)" else "Order: in order (tap for random)"
    }

    private fun accessibilityOn(): Boolean {
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return enabled.split(':').any { it.startsWith("$packageName/") && it.endsWith("BlockerService") }
    }

    private fun openAppInfo() {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
        )
    }

    private fun chooseApps() {
        val launcher = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = packageManager.queryIntentActivities(launcher, 0)
            .map { it.activityInfo.packageName to it.loadLabel(packageManager).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        val chosen = prefs.lockedApps.toMutableSet()
        val checked = BooleanArray(apps.size) { apps[it].first in chosen }
        AlertDialog.Builder(this)
            .setTitle("Apps to lock")
            .setMultiChoiceItems(apps.map { it.second }.toTypedArray(), checked) { _, which, isChecked ->
                if (isChecked) chosen.add(apps[which].first) else chosen.remove(apps[which].first)
            }
            .setPositiveButton("Save") { _, _ ->
                prefs.lockedApps = chosen
                refreshStatus()
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    // ---------- tiny UI helpers ----------

    private fun text(s: String, size: Float, bold: Boolean = false) = TextView(this).apply {
        text = s
        textSize = size
        if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        setPadding(0, dp(6), 0, dp(6))
    }

    private fun button(label: String, onClick: () -> Unit) = Button(this).apply {
        text = label
        isAllCaps = false
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
        setOnClickListener { onClick() }
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        private const val REQ_DOC = 42
    }
}
