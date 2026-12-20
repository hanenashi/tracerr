package io.github.hanenashi.tracerr

import android.content.SharedPreferences
import android.graphics.Color

/** App-local MRU of applied colours, independent of swatch presets and project history. */
internal class RecentColours(private val preferences: SharedPreferences) {
    var values: List<Int> = preferences.getString("recentColours", "").
        orEmpty().split(',').mapNotNull { it.toIntOrNull()?.or(Color.BLACK) }.distinct().take(8)
        private set

    fun record(color: Int) {
        val opaque = color or Color.BLACK
        val next = (listOf(opaque) + values.filterNot { it == opaque }).take(8)
        if (next == values) return
        values = next
        preferences.edit().putString("recentColours", values.joinToString(",")).apply()
    }

    fun applied(previous: Int, color: Int) {
        if (previous != color) record(previous)
        record(color)
    }

    fun previous(current: Int): Int? = values.firstOrNull { it != (current or Color.BLACK) }
}
