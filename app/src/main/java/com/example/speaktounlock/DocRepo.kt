package com.example.speaktounlock

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.OpenableColumns
import android.text.Html
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import java.io.File
import java.io.InputStream
import java.util.zip.ZipInputStream
import kotlin.random.Random

/** Reads your document once, cuts it into short excerpts, and hands them out one at a time. */
object DocRepo {
    private const val FILE = "excerpts.txt"
    private const val MIN_WORDS = 30
    private const val TARGET_WORDS = 90
    private const val MAX_WORDS = 140
    private val lock = Any()

    class ImportException(message: String) : Exception(message)

    data class Pick(val text: String, val index: Int, val total: Int)

    /** Used only when no document has been chosen yet. */
    val FALLBACK = listOf(
        "Honey is one of the few foods that can last almost forever. Archaeologists have found jars of honey in ancient tombs that were still safe to eat after thousands of years. " +
            "The secret is in its chemistry. Honey contains very little water, so bacteria cannot grow in it. It is also slightly acidic, and bees add a natural substance that helps protect it from spoiling. " +
            "Bees make honey by collecting nectar from flowers and drying it inside the hive with the beat of their wings. A single bee makes only a tiny amount in its whole life, which makes every spoonful a small miracle.",
        "The moon is slowly drifting away from the Earth. Every year it moves about the width of a finger, because the pull between the two worlds slowly changes the shape of the orbit. " +
            "Long ago the moon was much closer and looked far bigger in the sky. Tides were also stronger, and a day on Earth was shorter than it is now. " +
            "Scientists measure this tiny change using mirrors left on the moon by astronauts. They send a laser beam from Earth, then time how long the light takes to bounce back. This simple idea gives them a very exact distance."
    )

    // ------------------------------------------------------------------ importing

    /** Reads the chosen file, saves its excerpts, and returns how many there are. Run on a background thread. */
    fun import(ctx: Context, uri: Uri): Int {
        val app = ctx.applicationContext
        val name = displayName(app, uri)
        val ext = name.substringAfterLast('.', "").lowercase()
        val mime = app.contentResolver.getType(uri) ?: ""

        val raw: String = app.contentResolver.openInputStream(uri)?.use { input ->
            when {
                ext == "pdf" || mime == "application/pdf" -> readPdf(app, input)
                ext == "docx" || mime.contains("wordprocessingml") -> readDocx(input)
                ext == "epub" || mime == "application/epub+zip" -> readEpub(input)
                else -> input.bufferedReader().readText()
            }
        } ?: throw ImportException("Could not open that file.")

        val excerpts = makeExcerpts(raw)
        if (excerpts.isEmpty()) {
            throw ImportException("No readable text was found. Pictures of pages (scanned PDFs) do not work.")
        }
        synchronized(lock) {
            File(app.filesDir, FILE).writeText(excerpts.joinToString("\n"))
        }
        val prefs = Prefs(app)
        prefs.docName = name
        prefs.excerptCount = excerpts.size
        prefs.excerptIndex = 0
        return excerpts.size
    }

    private fun displayName(ctx: Context, uri: Uri): String {
        try {
            ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) {
                    val n = c.getString(0)
                    if (!n.isNullOrBlank()) return n
                }
            }
        } catch (e: Exception) {
            // fall through
        }
        return uri.lastPathSegment ?: "document"
    }

    private fun readPdf(ctx: Context, input: InputStream): String {
        PDFBoxResourceLoader.init(ctx)
        PDDocument.load(input).use { doc ->
            return PDFTextStripper().getText(doc)
        }
    }

    private fun readDocx(input: InputStream): String {
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                if (entry.name == "word/document.xml") {
                    val xml = zip.readBytes().toString(Charsets.UTF_8)
                    val withBreaks = xml
                        .replace("</w:p>", "\n")
                        .replace(Regex("<w:tab/>|<w:br/>"), " ")
                    val text = withBreaks.replace(Regex("<[^>]+>"), "")
                    return Html.fromHtml(text, Html.FROM_HTML_MODE_LEGACY).toString()
                }
                entry = zip.nextEntry
            }
        }
        throw ImportException("This does not look like a Word (.docx) file.")
    }

    private fun readEpub(input: InputStream): String {
        val parts = ArrayList<Pair<String, String>>()
        ZipInputStream(input).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val n = entry.name.lowercase()
                val isPage = n.endsWith(".xhtml") || n.endsWith(".html") || n.endsWith(".htm")
                val isIndex = n.contains("toc") || n.contains("nav")
                if (!entry.isDirectory && isPage && !isIndex) {
                    parts.add(entry.name to zip.readBytes().toString(Charsets.UTF_8))
                }
                entry = zip.nextEntry
            }
        }
        val sb = StringBuilder()
        for ((_, html) in parts.sortedBy { it.first }) {
            val cleaned = html
                .replace(Regex("(?is)<head.*?</head>"), " ")
                .replace(Regex("(?is)<(script|style).*?</\\1>"), " ")
            sb.append(Html.fromHtml(cleaned, Html.FROM_HTML_MODE_LEGACY).toString()).append("\n")
        }
        return sb.toString()
    }

    // ------------------------------------------------------------------ cutting into excerpts

    fun makeExcerpts(raw: String): List<String> {
        val text = raw
            .replace(Regex("(\\p{L})-\\s*\\n\\s*(\\p{Ll})"), "\$1\$2") // join words split across lines
            .replace(' ', ' ')
            .replace(Regex("\\s+"), " ")
            .trim()
        if (text.isEmpty()) return emptyList()

        val sentences = text.split(Regex("(?<=[.!?])\\s+"))
        val out = ArrayList<String>()
        val cur = ArrayList<String>()
        var curWords = 0

        fun flush() {
            if (curWords >= MIN_WORDS) {
                val c = cur.joinToString(" ")
                if (isGood(c)) out.add(c)
            }
            cur.clear()
            curWords = 0
        }

        for (s in sentences) {
            val w = s.count { it == ' ' } + 1
            if (w > MAX_WORDS) {
                flush()
                for (part in s.split(" ").chunked(100)) {
                    val c = part.joinToString(" ")
                    if (part.size >= MIN_WORDS && isGood(c)) out.add(c)
                }
                continue
            }
            if (curWords + w > MAX_WORDS && curWords >= MIN_WORDS) flush()
            cur.add(s)
            curWords += w
            if (curWords >= TARGET_WORDS) flush()
        }
        flush()
        return out
    }

    /** Skips tables, page numbers and reference lists: too many words with digits. */
    private fun isGood(chunk: String): Boolean {
        val words = chunk.split(" ")
        val withDigits = words.count { w -> w.any { it.isDigit() } }
        return withDigits * 10 <= words.size
    }

    // ------------------------------------------------------------------ handing out excerpts

    /** Calls back on the main thread with the excerpt to read. */
    fun nextExcerpt(ctx: Context, callback: (Pick) -> Unit) {
        val app = ctx.applicationContext
        val main = Handler(Looper.getMainLooper())
        Thread {
            val pick = pick(app)
            main.post { callback(pick) }
        }.start()
    }

    private fun pick(ctx: Context): Pick {
        val prefs = Prefs(ctx)
        val n = prefs.excerptCount
        if (n > 0) {
            val idx = if (prefs.randomOrder) Random.nextInt(n) else prefs.excerptIndex % n
            excerptAt(ctx, idx)?.let { return Pick(it, idx, n) }
        }
        return Pick(FALLBACK.random(), -1, 0)
    }

    private fun excerptAt(ctx: Context, index: Int): String? = synchronized(lock) {
        val f = File(ctx.filesDir, FILE)
        if (!f.exists()) return null
        f.useLines { lines -> lines.drop(index).firstOrNull() }
    }

    /** Call after a successful read, so "in order" mode moves on to the next excerpt. */
    fun markRead(ctx: Context, pick: Pick) {
        val prefs = Prefs(ctx)
        if (pick.index >= 0 && pick.total > 0 && !prefs.randomOrder) {
            prefs.excerptIndex = (pick.index + 1) % pick.total
        }
    }
}
