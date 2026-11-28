package com.example.speaktounlock

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

/** The "read this aloud to unlock" screen. */
class LockActivity : Activity() {
    private lateinit var prefs: Prefs
    private lateinit var titleView: TextView
    private lateinit var articleView: TextView
    private lateinit var statusView: TextView
    private lateinit var bar: ProgressBar
    private lateinit var startBtn: Button
    private lateinit var emergencyBtn: Button

    private var target: String? = null
    private var pick: DocRepo.Pick? = null
    private var articleWords: List<String> = emptyList()
    private val committed = ArrayList<String>()
    private var partial: List<String> = emptyList()
    private var listening = false
    private var done = false
    private var errorStreak = 0
    private var recognizer: SpeechRecognizer? = null
    private var timer: CountDownTimer? = null
    private val handler = Handler(Looper.getMainLooper())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        prefs = Prefs(this)
        target = intent.getStringExtra(EXTRA_TARGET)
        buildUi()

        articleView.text = "Getting your excerpt..."
        startBtn.isEnabled = false
        DocRepo.nextExcerpt(this) { p ->
            if (isFinishing) return@nextExcerpt
            pick = p
            articleView.text = p.text
            articleWords = Matcher.words(p.text)
            if (p.index >= 0) {
                titleView.text = "Read this aloud to unlock your apps for 12 hours\n(excerpt ${p.index + 1} of ${p.total})"
            } else {
                titleView.text = "Read this aloud to unlock your apps for 12 hours\n(sample text: choose a document in the app)"
            }
            startBtn.isEnabled = true
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        intent.getStringExtra(EXTRA_TARGET)?.let { target = it }
    }

    private fun buildUi() {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(Color.parseColor("#101418"))
            setPadding(dp(20), dp(36), dp(20), dp(20))
        }
        titleView = TextView(this).apply {
            text = "Read this aloud to unlock your apps for 12 hours"
            textSize = 18f
            setTextColor(Color.WHITE)
            setTypeface(typeface, android.graphics.Typeface.BOLD)
        }
        root.addView(titleView)

        articleView = TextView(this).apply {
            textSize = 20f
            setTextColor(Color.parseColor("#E8EAED"))
            setLineSpacing(0f, 1.3f)
            setPadding(0, dp(16), 0, dp(16))
        }
        root.addView(
            ScrollView(this).apply { addView(articleView) },
            LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f)
        )

        bar = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
        }
        root.addView(bar)

        statusView = TextView(this).apply {
            text = "Tap Start reading, then read the whole article out loud."
            textSize = 15f
            setTextColor(Color.parseColor("#9AA0A6"))
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, dp(8))
        }
        root.addView(statusView)

        startBtn = Button(this).apply {
            text = "Start reading"
            setOnClickListener { if (listening) stopListening() else startListening() }
        }
        root.addView(startBtn)

        // Emergency exit: 30 second wait, then 5 minutes of access. Delete this button if you want no escape.
        emergencyBtn = Button(this).apply {
            text = "Emergency (wait 30s, get 5 min)"
            setOnClickListener { startEmergency() }
        }
        root.addView(emergencyBtn)

        root.addView(Button(this).apply {
            text = "Go back home"
            setOnClickListener { goHome() }
        })

        setContentView(root)
    }

    // ---------------- listening ----------------

    private fun startListening() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), 1)
            return
        }
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            statusView.text = "No speech recognition found. Install or enable the Google app."
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(listener)
            }
        }
        listening = true
        errorStreak = 0
        startBtn.text = "Stop"
        statusView.text = "Listening... start reading."
        beginSession()
    }

    private fun stopListening() {
        listening = false
        handler.removeCallbacks(restart)
        recognizer?.cancel()
        startBtn.text = "Start reading"
    }

    private val restart = Runnable { if (listening && !done) beginSession() }

    private fun beginSession() {
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            .putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
        recognizer?.startListening(i)
    }

    private fun firstText(b: Bundle?): List<String> {
        val s = b?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull() ?: ""
        return Matcher.words(s)
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {}
        override fun onBeginningOfSpeech() {}
        override fun onRmsChanged(rmsdB: Float) {}
        override fun onBufferReceived(buffer: ByteArray?) {}
        override fun onEndOfSpeech() {}
        override fun onEvent(eventType: Int, params: Bundle?) {}

        override fun onPartialResults(partialResults: Bundle?) {
            errorStreak = 0
            partial = firstText(partialResults)
            refreshProgress()
        }

        override fun onResults(results: Bundle?) {
            errorStreak = 0
            committed.addAll(firstText(results))
            partial = emptyList()
            refreshProgress()
            if (listening && !done) handler.postDelayed(restart, 200)
        }

        override fun onError(error: Int) {
            partial = emptyList()
            if (!listening || done) return
            when (error) {
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    stopListening()
                    statusView.text = "Microphone permission is needed."
                }
                SpeechRecognizer.ERROR_NO_MATCH, SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> {
                    handler.postDelayed(restart, 300)
                }
                else -> {
                    errorStreak++
                    if (errorStreak > 8) {
                        stopListening()
                        statusView.text = "Speech recognition keeps failing (code $error). Check internet and the Google app."
                    } else {
                        recognizer?.cancel()
                        handler.postDelayed(restart, 800)
                    }
                }
            }
        }
    }

    private fun refreshProgress() {
        val spoken = committed + partial
        val ratio = Matcher.coverage(articleWords, spoken)
        val pct = (ratio * 100).toInt().coerceIn(0, 100)
        bar.progress = pct
        statusView.text = "Matched $pct% (need ${(Matcher.PASS_RATIO * 100).toInt()}%)"
        if (ratio >= Matcher.PASS_RATIO && !done) success()
    }

    private fun success() {
        done = true
        stopListening()
        prefs.unlockFor(Prefs.UNLOCK_MS)
        pick?.let { DocRepo.markRead(this, it) }
        Toast.makeText(this, "Unlocked for 12 hours", Toast.LENGTH_LONG).show()
        openTargetAndClose()
    }

    // ---------------- emergency / exit ----------------

    private fun startEmergency() {
        emergencyBtn.isEnabled = false
        timer = object : CountDownTimer(30_000, 1000) {
            override fun onTick(msLeft: Long) {
                emergencyBtn.text = "Emergency unlock in ${msLeft / 1000 + 1}s"
            }

            override fun onFinish() {
                done = true
                stopListening()
                prefs.unlockFor(5 * 60 * 1000L)
                openTargetAndClose()
            }
        }.start()
    }

    private fun openTargetAndClose() {
        target?.let { pkg ->
            packageManager.getLaunchIntentForPackage(pkg)?.let {
                it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                startActivity(it)
            }
        }
        finish()
    }

    private fun goHome() {
        startActivity(
            Intent(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_HOME)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        finish()
    }

    @Deprecated("Back always goes home so the locked app is not reachable")
    override fun onBackPressed() {
        goHome()
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 1 && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            startListening()
        } else {
            statusView.text = "Microphone permission is needed to check your reading."
        }
    }

    override fun onStop() {
        super.onStop()
        stopListening()
    }

    override fun onDestroy() {
        super.onDestroy()
        timer?.cancel()
        handler.removeCallbacksAndMessages(null)
        recognizer?.destroy()
        recognizer = null
    }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object {
        const val EXTRA_TARGET = "target"
    }
}
