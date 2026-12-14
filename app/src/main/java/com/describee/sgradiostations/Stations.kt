package com.describee.sgradiostations

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import java.io.ByteArrayOutputStream
import java.io.File

data class Station(
    val id: String,
    val name: String,
    val freq: String,
    val genre: String,
    val color: Int,
    val urls: List<String>,
    val npMount: String,
)

private const val STW = "https://playerservices.streamtheworld.com/api/livestream-redirect/"

private fun mc(id: String, name: String, freq: String, genre: String, color: String, mount: String) =
    Station(id, name, freq, genre, Color.parseColor(color),
        listOf("$STW${mount}AAC.aac", "$STW$mount.mp3"), mount)

private fun sph(id: String, name: String, freq: String, genre: String, color: String, mount: String) =
    Station(id, name, freq, genre, Color.parseColor(color), listOf("$STW$mount.mp3"), mount)

object Stations {
    val all: List<Station> = listOf(
        mc("class95", "CLASS 95", "95.0", "English hits", "#E4002B", "CLASS95"),
        mc("987", "987", "98.7", "Top 40", "#FF5A00", "987FM"),
        sph("kiss92", "Kiss92", "92.0", "English hits", "#D6006E", "KISS_92"),
        sph("onefm", "ONE FM 91.3", "91.3", "English talk & hits", "#0057B8", "ONE_FM_913"),
        mc("gold905", "GOLD 905", "90.5", "Classic hits", "#C9A227", "GOLD905"),
        sph("power98", "Power 98", "98.0", "Love songs", "#1B998B", "POWER98_LOVESONGS"),
        mc("cna938", "CNA938", "93.8", "News & talk", "#B00020", "938NOW"),
        sph("moneyfm", "Money FM 89.3", "89.3", "Business & finance", "#00875A", "MONEY_893"),
        mc("symphony924", "Symphony 924", "92.4", "Classical", "#5B3A8E", "SYMPHONY924"),
        mc("yes933", "YES 933", "93.3", "Chinese pop", "#E6007E", "YES933"),
        mc("love972", "LOVE 972", "97.2", "Chinese ballads", "#E5457A", "LOVE972FM"),
        mc("capital958", "Capital 958", "95.8", "Chinese news & talk", "#003B7A", "CAPITAL958FM"),
        sph("ufm1003", "UFM100.3", "100.3", "Chinese hits", "#F39200", "UFM_1003"),
        sph("hao963", "HAO 96.3", "96.3", "Chinese classics", "#C8102E", "HAO_963"),
        sph("883jia", "883JIA", "88.3", "Chinese hits", "#00A3E0", "883JIA"),
        mc("warna942", "Warna 94.2", "94.2", "Malay", "#00843D", "WARNA942FM"),
        mc("ria897", "RIA 89.7", "89.7", "Malay hits", "#7B2CBF", "RIA897FM"),
        mc("oli968", "Oli 968", "96.8", "Tamil", "#E87722", "OLI968FM"),
    )

    fun byId(id: String?) = all.firstOrNull { it.id == id }

    fun search(q: String): Station? {
        val n = q.lowercase().replace(Regex("[^a-z0-9.]"), "")
        if (n.isEmpty()) return null
        return all.firstOrNull { it.name.lowercase().replace(Regex("[^a-z0-9.]"), "") == n }
            ?: all.firstOrNull { n.contains(it.freq) || n.contains(it.freq.replace(".", "")) }
            ?: all.firstOrNull { it.name.lowercase().replace(Regex("[^a-z0-9.]"), "").contains(n) }
            ?: all.firstOrNull { n.contains(it.name.lowercase().replace(Regex("[^a-z0-9]"), "").take(4)) }
    }

    private val artCache = HashMap<String, ByteArray>()
    private var dir: File? = null

    fun init(c: android.content.Context) { if (dir == null) dir = File(c.filesDir, "logos").apply { mkdirs() } }
    fun logoFile(id: String): File? = dir?.let { File(it, "$id.png") }
    fun hasLogo(id: String) = logoFile(id)?.exists() == true
    fun invalidate(id: String) { artCache.remove(id) }

    fun artwork(s: Station): ByteArray = artCache.getOrPut(s.id) {
        logoFile(s.id)?.takeIf { it.exists() }?.let { return@getOrPut it.readBytes() }
        val size = 320
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(s.color)
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Color.WHITE; textAlign = Paint.Align.CENTER
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        }
        // Station name big (shrunk to fit), frequency small underneath.
        var ts = 96f
        p.textSize = ts
        while (p.measureText(s.name) > size - 36 && ts > 30f) { ts -= 2f; p.textSize = ts }
        c.drawText(s.name, size / 2f, size / 2f + ts * 0.3f, p)
        p.textSize = 40f; p.typeface = Typeface.DEFAULT; p.alpha = 220
        c.drawText("${s.freq} FM", size / 2f, size / 2f + ts * 0.3f + 62f, p)
        val out = ByteArrayOutputStream()
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
    }

    fun mediaItem(s: Station, urlIndex: Int = 0, song: String? = null, artist: String? = null, group: String? = null): MediaItem {
        val extras = Bundle().apply {
            putInt("urlIndex", urlIndex)
            // Android Auto shows items with the same group title under one heading.
            if (group != null) putString(androidx.media3.session.MediaConstants.EXTRAS_KEY_CONTENT_STYLE_GROUP_TITLE, group)
            if (song != null) putString("np", listOfNotNull(song, artist).joinToString(" — "))
        }
        return MediaItem.Builder()
            .setMediaId(s.id)
            .setUri(Uri.parse(s.urls[urlIndex.coerceIn(0, s.urls.lastIndex)]))
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(song ?: s.name)
                    .setArtist(if (song != null) listOfNotNull(artist, s.name).joinToString(" · ") else "${s.freq} FM · ${s.genre}")
                    .setAlbumTitle(s.name)
                    .setStation(s.name)
                    .setGenre(s.genre)
                    .setArtworkData(artwork(s), MediaMetadata.PICTURE_TYPE_FRONT_COVER)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_RADIO_STATION)
                    .setExtras(extras)
                    .build()
            ).build()
    }
}
