package com.example.speaktounlock

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Gets articles written by AI, keeps a few in stock, and falls back to built-in ones. */
object ArticleRepo {
    private const val MODEL = "claude-haiku-5-5"
    private const val STOCK = 5

    @Volatile
    private var filling = false

    val FALLBACK = listOf(
        "Honey is one of the few foods that can last almost forever. Archaeologists have found jars of honey in ancient tombs that were still safe to eat after thousands of years. " +
            "The secret is in its chemistry. Honey contains very little water, so bacteria cannot grow in it. It is also slightly acidic, and bees add a natural substance that helps protect it from spoiling. " +
            "Bees make honey by collecting nectar from flowers and drying it inside the hive with the beat of their wings. A single bee makes only a tiny amount in its whole life, which makes every spoonful a small miracle.",
        "The moon is slowly drifting away from the Earth. Every year it moves about the width of a finger, because the pull between the two worlds slowly changes the shape of the orbit. " +
            "Long ago the moon was much closer and looked far bigger in the sky. Tides were also stronger, and a day on Earth was shorter than it is now. " +
            "Scientists measure this tiny change using mirrors left on the moon by astronauts. They send a laser beam from Earth, then time how long the light takes to bounce back. This simple idea gives them a very exact distance."
    )

    /** Calls back on the main thread with an article, as fast as possible. */
    fun nextArticle(ctx: Context, callback: (String) -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            val prefs = Prefs(app)
            var article = prefs.takeArticle()
            if (article == null && prefs.apiKey.isNotBlank()) {
                article = fetch(app, prefs.pickTopic())
            }
            val result = article ?: FALLBACK.random()
            main.post { callback(result) }
            refill(app)
        }.start()
    }

    /** Tops up the stock of ready articles in the background. */
    fun refill(ctx: Context) {
        val app = ctx.applicationContext
        val prefs = Prefs(app)
        if (prefs.apiKey.isBlank() || filling) return
        filling = true
        Thread {
            try {
                while (prefs.cachedCount() < STOCK) {
                    val a = fetch(app, prefs.pickTopic()) ?: break
                    prefs.addArticle(a)
                }
            } finally {
                filling = false
            }
        }.start()
    }

    /** Asks the AI for one article. Returns null on any problem and saves the reason in Prefs.lastError. */
    fun fetch(ctx: Context, topic: String): String? {
        val prefs = Prefs(ctx)
        val prompt = "Write a short, interesting, factual article about: $topic. " +
            "Exactly one paragraph of about 110 words, in simple clear English that is easy to read aloud. " +
            "Use words only: no digits, no symbols, no lists, no title, no quotation marks. " +
            "Output only the article text."
        return try {
            val body = JSONObject()
                .put("model", MODEL)
                .put("max_tokens", 400)
                .put(
                    "messages",
                    JSONArray().put(JSONObject().put("role", "user").put("content", prompt))
                )
            val conn = URL("https://api.anthropic.com/v1/messages").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.connectTimeout = 15000
            conn.readTimeout = 45000
            conn.doOutput = true
            conn.setRequestProperty("content-type", "application/json")
            conn.setRequestProperty("x-api-key", prefs.apiKey)
            conn.setRequestProperty("anthropic-version", "2023-06-01")
            conn.outputStream.use { it.write(body.toString().toByteArray()) }

            val code = conn.responseCode
            if (code !in 200..299) {
                val err = conn.errorStream?.bufferedReader()?.use { it.readText() } ?: ""
                prefs.lastError = "AI error $code: ${err.take(200)}"
                return null
            }
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val out = JSONObject(text).getJSONArray("content").getJSONObject(0).getString("text").trim()
            if (out.length < 40) {
                prefs.lastError = "AI gave a very short answer"
                null
            } else {
                prefs.lastError = ""
                out
            }
        } catch (e: Exception) {
            prefs.lastError = "Could not reach AI: ${e.javaClass.simpleName} ${e.message ?: ""}".take(200)
            null
        }
    }
}
