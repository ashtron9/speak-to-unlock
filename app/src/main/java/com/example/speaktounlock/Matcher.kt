package com.example.speaktounlock

/** Compares what you said with the excerpt, forgiving small speech-recognition mistakes. */
object Matcher {
    const val PASS_RATIO = 0.85

    /**
     * Splits text into plain lowercase words. Words containing digits are dropped on purpose,
     * because speech recognition writes numbers inconsistently ("twenty" vs "20").
     */
    fun words(text: String): List<String> =
        text.lowercase()
            .replace(Regex("['’]"), "")
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .trim()
            .split(" ")
            .filter { it.isNotEmpty() && it.none { c -> c.isDigit() } }

    /** Share of excerpt words that were spoken, in the right order (0.0 to 1.0). */
    fun coverage(article: List<String>, spoken: List<String>): Double {
        if (article.isEmpty()) return 1.0
        val n = article.size
        val m = spoken.size
        if (m == 0) return 0.0
        var prev = IntArray(m + 1)
        var cur = IntArray(m + 1)
        for (i in 1..n) {
            for (j in 1..m) {
                cur[j] = if (article[i - 1] == spoken[j - 1]) {
                    prev[j - 1] + 1
                } else {
                    maxOf(prev[j], cur[j - 1])
                }
            }
            val tmp = prev
            prev = cur
            cur = tmp
        }
        return prev[m].toDouble() / n
    }
}
