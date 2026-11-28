package com.example.speaktounlock

import android.content.Context

/** All saved settings and the unlock timer live here. */
class Prefs(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("stu", Context.MODE_PRIVATE)

    var lockedApps: Set<String>
        get() = sp.getStringSet("locked", emptySet()) ?: emptySet()
        set(value) {
            sp.edit().putStringSet("locked", HashSet(value)).apply()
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

    // ---- the document you chose ----

    var docName: String
        get() = sp.getString("docName", "") ?: ""
        set(value) {
            sp.edit().putString("docName", value).apply()
        }

    /** How many excerpts were cut from the document. */
    var excerptCount: Int
        get() = sp.getInt("excerptCount", 0)
        set(value) {
            sp.edit().putInt("excerptCount", value).apply()
        }

    /** Which excerpt is next (used in "in order" mode). */
    var excerptIndex: Int
        get() = sp.getInt("excerptIndex", 0)
        set(value) {
            sp.edit().putInt("excerptIndex", value).apply()
        }

    /** false = read the document in order, true = random excerpt each time. */
    var randomOrder: Boolean
        get() = sp.getBoolean("random", false)
        set(value) {
            sp.edit().putBoolean("random", value).apply()
        }

    companion object {
        const val UNLOCK_MS = 12L * 60 * 60 * 1000
    }
}
