package com.describee.sgradiostations

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Small in-memory log of what Android Auto / the Google app asked for, viewable in the app. */
object BrowseLog {
    private val lines = ArrayDeque<String>()
    private val fmt = SimpleDateFormat("HH:mm:ss", Locale.US)
    @Synchronized fun add(s: String) {
        lines.addFirst("${fmt.format(Date())}  $s")
        while (lines.size > 60) lines.removeLast()
    }
    @Synchronized fun dump(): String = if (lines.isEmpty()) "Nothing yet. Connect to Android Auto, then come back here." else lines.joinToString("\n")
}
