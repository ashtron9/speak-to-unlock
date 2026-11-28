package com.example.speaktounlock

import android.content.Context
import org.json.JSONArray

/** All saved settings and the unlock timer live here. */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("stu", Context.MODE_PRIVATE)

    var lockedApps: Set<String>
        get() = sp.getStringSet("locked", emptySet()) ?: emptySet()
        set(value) {
            sp.edit().putStringSet("locked", HashSet(value)).apply()
        }

    var apiKey: String
        get() = sp.getString("key", "") ?: ""
        set(value) {
            sp.edit().putString("key", value.trim()).apply()
        }

    var topics: String
        get() = sp.getString("topics", "space, history, science, health") ?: ""
        set(value) {
            sp.edit().putString("topics", value).apply()
        }

    var lastError: String
        get() = sp.getString("err", "") ?: ""
        set(value) {
            sp.edit().putString("err", value).apply()
        }

    var unlockedUntil: Long
        get() = sp.getLong("until", 0L)
        set(value) {
            sp.edit().putLong("until", value).apply()
        }

    fun isUnlocked(): Boolean = System.currentTimeMillis() < unlockedUntil

    fun unlockFor(ms: Long) {
        unlockedUntil = System.currentTimeMillis() + ms
    }

    fun pickTopic(): String =
        topics.split(",").map { it.trim() }.filter { it.isNotEmpty() }.randomOrNull()
            ?: "an interesting fact about science"

    // ---- small stock of ready-made AI articles, so the lock screen opens instantly ----

    fun cachedCount(): Int = synchronized(LOCK) { loadCache().length() }

    fun addArticle(text: String) = synchronized(LOCK) {
        val arr = loadCache()
        arr.put(text)
        sp.edit().putString("cache", arr.toString()).apply()
    }

    fun takeArticle(): String? = synchronized(LOCK) {
        val arr = loadCache()
        if (arr.length() == 0) return null
        val first = arr.getString(0)
        val rest = JSONArray()
        for (i in 1 until arr.length()) rest.put(arr.getString(i))
        sp.edit().putString("cache", rest.toString()).apply()
        first
    }

    private fun loadCache(): JSONArray =
        try {
            JSONArray(sp.getString("cache", "[]"))
        } catch (e: Exception) {
            JSONArray()
        }

    companion object {
        private val LOCK = Any()
        const val UNLOCK_MS = 12L * 60 * 60 * 1000
    }
}
