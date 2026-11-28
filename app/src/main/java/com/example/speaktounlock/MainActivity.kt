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
import android.text.InputType
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.text.DateFormat
import java.util.Date

/** Setup screen: permissions, which apps to lock, topics, and the AI key. */
class MainActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var statusView: TextView
    private lateinit var keyField: EditText
    private lateinit var topicField: EditText

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(32), dp(20), dp(32))
        }
        setContentView(ScrollView(this).apply { addView(root) })

        root.addView(text("Speak to Unlock", 26f, bold = true))
        root.addView(text("Locked apps open only after you read an article aloud. Then they stay open for 12 hours.", 15f))

        statusView = text("", 15f).apply { setPadding(0, dp(16), 0, dp(8)) }
        root.addView(statusView)

        root.addView(text("Setup (do these once)", 18f, bold = true))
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

        root.addView(text("Your apps", 18f, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        root.addView(button("Choose apps to lock") { chooseApps() })

        root.addView(text("Article topics (separate with commas)", 18f, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        topicField = EditText(this).apply {
            setText(prefs.topics)
            hint = "e.g. black holes, ancient Rome, nutrition"
        }
        root.addView(topicField)
        root.addView(button("Add popular topics") { choosePresets() })

        root.addView(text("AI key (Anthropic API key)", 18f, bold = true).apply { setPadding(0, dp(20), 0, 0) })
        keyField = EditText(this).apply {
            setText(prefs.apiKey)
            hint = "sk-ant-..."
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
        }
        root.addView(keyField)
        root.addView(button("Save and test AI") { saveAndTestAi() })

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
        ArticleRepo.refill(this)
    }

    override fun onPause() {
        super.onPause()
        saveFields()
    }

    private fun saveFields() {
        prefs.topics = topicField.text.toString()
        prefs.apiKey = keyField.text.toString()
    }

    private fun refreshStatus() {
        fun tick(ok: Boolean) = if (ok) "ON " else "OFF"
        val mic = checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
        val unlock = if (prefs.isUnlocked())
            "Apps unlocked until " + DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT)
                .format(Date(prefs.unlockedUntil))
        else "Apps are LOCKED"
        statusView.text = buildString {
            appendLine("Accessibility: ${tick(accessibilityOn())}")
            appendLine("Display over apps: ${tick(Settings.canDrawOverlays(this@MainActivity))}")
            appendLine("Microphone: ${tick(mic)}")
            appendLine("Locked apps chosen: ${prefs.lockedApps.size}")
            appendLine("AI articles ready: ${prefs.cachedCount()}")
            append(unlock)
        }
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

    private fun choosePresets() {
        val presets = arrayOf(
            "space", "history", "science", "health", "nature", "animals", "technology",
            "psychology", "money and business", "geography", "inventions", "food", "sports"
        )
        val current = topicField.text.toString().split(",").map { it.trim().lowercase() }.toSet()
        val checked = BooleanArray(presets.size) { presets[it] in current }
        AlertDialog.Builder(this)
            .setTitle("Pick topics")
            .setMultiChoiceItems(presets, checked) { _, which, isChecked -> checked[which] = isChecked }
            .setPositiveButton("Add") { _, _ ->
                val existing = topicField.text.toString().split(",").map { it.trim() }.filter { it.isNotEmpty() }.toMutableList()
                presets.forEachIndexed { i, p ->
                    if (checked[i] && existing.none { it.equals(p, true) }) existing.add(p)
                }
                topicField.setText(existing.joinToString(", "))
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun saveAndTestAi() {
        saveFields()
        if (prefs.apiKey.isBlank()) {
            Toast.makeText(this, "Paste your API key first", Toast.LENGTH_LONG).show()
            return
        }
        Toast.makeText(this, "Testing AI...", Toast.LENGTH_SHORT).show()
        val main = Handler(Looper.getMainLooper())
        Thread {
            val article = ArticleRepo.fetch(applicationContext, prefs.pickTopic())
            main.post {
                val msg = if (article != null) {
                    prefs.addArticle(article)
                    "AI works. Sample: " + article.take(120) + "..."
                } else {
                    prefs.lastError.ifBlank { "AI test failed" }
                }
                AlertDialog.Builder(this).setMessage(msg).setPositiveButton("OK", null).show()
                refreshStatus()
            }
        }.start()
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
}
