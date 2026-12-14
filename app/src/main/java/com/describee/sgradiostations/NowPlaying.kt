package com.describee.sgradiostations

import java.net.HttpURLConnection
import java.net.URL

object NowPlaying {
    /** Returns (song, artist) or null if the station isn't publishing track info right now. */
    fun fetch(mount: String): Pair<String, String?>? = try {
        val c = URL("https://np.tritondigital.com/public/nowplaying?mountName=$mount&numberToFetch=1&eventType=track")
            .openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 8000
        val xml = c.inputStream.bufferedReader().use { it.readText() }
        c.disconnect()
        fun prop(n: String) = Regex("name=\"$n\"><!\\[CDATA\\[(.*?)]]>").find(xml)?.groupValues?.get(1)?.trim()?.ifBlank { null }
        val title = prop("cue_title")
        val start = prop("cue_time_start")?.toLongOrNull()
        val dur = prop("cue_time_duration")?.toLongOrNull()
        // Drop stale entries (e.g. during talk segments the feed keeps the last song).
        val stale = start != null && dur != null && System.currentTimeMillis() > start + dur + 120_000
        if (title == null || stale) null else tidy(title) to prop("track_artist_name")?.let(::tidy)
    } catch (e: Exception) { null }

    /** "PHARRELL WILLIAMS" -> "Pharrell Williams"; leaves mixed-case and CJK text alone. */
    private fun tidy(s: String): String =
        if (s.any { it.isLowerCase() } || s.none { it in 'A'..'Z' }) s
        else s.lowercase().split(" ").joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }
}
