package com.describee.sgradiostations

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import androidx.media3.session.CommandButton
import androidx.media3.session.SessionCommand
import androidx.media3.session.SessionResult
import android.os.Bundle
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture

class RadioService : MediaLibraryService() {

    private lateinit var player: ExoPlayer
    private lateinit var session: MediaLibrarySession
    private val handler = Handler(Looper.getMainLooper())
    private var retries = 0
    private val io = java.util.concurrent.Executors.newSingleThreadExecutor()
    private var lastNp: String? = null

    /** Polls Triton's public now-playing feed (works from anywhere, unlike the streams). */
    private val npPoll = object : Runnable {
        override fun run() {
            handler.removeCallbacks(this)
            val item = player.currentMediaItem
            val st = Stations.byId(item?.mediaId)
            if (st != null && player.playWhenReady) {
                val idx = player.currentMediaItemIndex
                io.execute {
                    val np = NowPlaying.fetch(st.npMount)
                    handler.post {
                        if (player.currentMediaItem?.mediaId != st.id) return@post
                        val key = np?.let { "${it.first}|${it.second}" }
                        if (key != lastNp) {
                            lastNp = key
                            val urlIdx = player.currentMediaItem?.mediaMetadata?.extras?.getInt("urlIndex") ?: 0
                            player.replaceMediaItem(idx, Stations.mediaItem(st, urlIdx, np?.first, np?.second))
                        }
                    }
                }
            }
            handler.postDelayed(this, 15_000)
        }
    }

    companion object {
        const val ROOT = "root"
        const val FAVS = "favs_folder"
        const val ALL = "all_folder"
        const val SUGGESTED = "suggested_root"
        const val GOOGLE_APP = "com.google.android.googlequicksearchbox"
        const val PREFS = "sgradio"
        const val KEY_LAST = "last"
        const val KEY_RECENT = "recent"
        const val RECENT = "recent_folder"
    }

    override fun onCreate() {
        super.onCreate()
        Stations.init(this)
        val http = DefaultHttpDataSource.Factory()
            .setAllowCrossProtocolRedirects(true)
            .setUserAgent("SGRadio/1.0 (Android)")
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(20_000)

        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(this).setDataSourceFactory(http))
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(C.USAGE_MEDIA)
                    .setContentType(C.AUDIO_CONTENT_TYPE_MUSIC)
                    .build(), true
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.repeatMode = Player.REPEAT_MODE_ALL
        player.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) = recover()
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_READY) retries = 0
            }
            override fun onIsPlayingChanged(isPlaying: Boolean) {
                if (isPlaying) handler.post(npPoll)
            }
            override fun onMediaItemTransition(item: MediaItem?, reason: Int) {
                updateFavButton()
                if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) {
                    retries = 0; lastNp = null; handler.post(npPoll)
                }
                item?.mediaId?.let {
                    val p = getSharedPreferences(PREFS, MODE_PRIVATE)
                    val recent = (listOf(it) + p.getString(KEY_RECENT, "")!!.split(",").filter { r -> r.isNotBlank() && r != it }).take(10)
                    p.edit().putString(KEY_LAST, it).putString(KEY_RECENT, recent.joinToString(",")).apply()
                }
            }
        })

        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        session = MediaLibrarySession.Builder(this, player, Callback())
            .setSessionActivity(open)
            .build()
        getSharedPreferences(PREFS, MODE_PRIVATE).registerOnSharedPreferenceChangeListener(favListener)
    }

    /** Try the station's backup stream, then keep retrying (tunnels, patchy coverage). */
    private fun recover() {
        val idx = player.currentMediaItemIndex
        val item = player.currentMediaItem ?: return
        val st = Stations.byId(item.mediaId) ?: return
        val urlIdx = item.mediaMetadata.extras?.getInt("urlIndex") ?: 0
        retries++
        if (retries > 30) return
        val next = (urlIdx + 1) % st.urls.size  // alternate AAC / MP3 on each retry
        val delay = if (retries == 1) 500L else 3_000L
        handler.postDelayed({
            if (idx < player.mediaItemCount) {
                player.replaceMediaItem(idx, Stations.mediaItem(st, next))
                player.seekToDefaultPosition(idx)
                player.prepare()
                player.play()
            }
        }, delay)
    }

    /** Next/previous cycles through favourites when playing a favourite, otherwise all stations. */
    private fun playlistStartingAt(st: Station): MediaSession.MediaItemsWithStartPosition {
        val favs = Favourites.stations(this)
        val list = if (st in favs) favs else Stations.all
        return MediaSession.MediaItemsWithStartPosition(
            list.map { Stations.mediaItem(it) }, list.indexOf(st).coerceAtLeast(0), C.TIME_UNSET
        )
    }

    private val favListener = android.content.SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "logo_ver") {
            session.notifyChildrenChanged(FAVS, Favourites.ids(this).size, null)
            session.notifyChildrenChanged(ALL, Stations.all.size, null)
            val cur = Stations.byId(player.currentMediaItem?.mediaId)
            if (cur != null) {
                val md = player.currentMediaItem!!.mediaMetadata
                val urlIdx = md.extras?.getInt("urlIndex") ?: 0
                val np = md.extras?.getString("np")
                val song = if (np != null) md.title?.toString() else null
                val artist = if (np != null) md.artist?.toString()?.removeSuffix(" · ${cur.name}")?.takeIf { it != cur.name } else null
                player.replaceMediaItem(player.currentMediaItemIndex, Stations.mediaItem(cur, urlIdx, song, artist))
            }
        }
        if (key == Favourites.KEY) {
            updateFavButton()
            session.notifyChildrenChanged(ROOT, 2, null)
            session.notifyChildrenChanged(FAVS, Favourites.ids(this).size, null)
            session.notifyChildrenChanged(SUGGESTED, 10, null)
            // Keep next/previous in step with the new favourites order.
            val cur = Stations.byId(player.currentMediaItem?.mediaId)
            if (cur != null && player.mediaItemCount > 0) {
                val p = playlistStartingAt(cur)
                val idx = player.currentMediaItemIndex
                val before = p.mediaItems.subList(0, p.startIndex)
                val after = p.mediaItems.subList(p.startIndex + 1, p.mediaItems.size)
                player.removeMediaItems(idx + 1, player.mediaItemCount)
                player.removeMediaItems(0, idx)
                player.addMediaItems(0, before)
                player.addMediaItems(after)
            }
        }
    }

    private val favCommand = SessionCommand("TOGGLE_FAV", Bundle.EMPTY)

    /** Star button on the Android Auto / notification player that favourites the current station. */
    private fun updateFavButton() {
        if (!::session.isInitialized) return
        val id = player.currentMediaItem?.mediaId
        if (Stations.byId(id) == null) { session.setCustomLayout(emptyList()); return }
        val fav = Favourites.isFav(this, id!!)
        session.setCustomLayout(listOf(
            CommandButton.Builder()
                .setDisplayName(if (fav) "Remove from favourites" else "Add to favourites")
                .setIconResId(if (fav) R.drawable.ic_star_on else R.drawable.ic_star_off)
                .setSessionCommand(favCommand)
                .build()
        ))
    }

    private inner class Callback : MediaLibrarySession.Callback {
        override fun onConnect(
            session: MediaSession, controller: MediaSession.ControllerInfo
        ): MediaSession.ConnectionResult =
            MediaSession.ConnectionResult.AcceptedResultBuilder(session)
                .setAvailableSessionCommands(
                    MediaSession.ConnectionResult.DEFAULT_SESSION_AND_LIBRARY_COMMANDS.buildUpon().add(favCommand).build()
                ).build()

        override fun onPostConnect(session: MediaSession, controller: MediaSession.ControllerInfo) = updateFavButton()

        override fun onCustomCommand(
            session: MediaSession, controller: MediaSession.ControllerInfo,
            customCommand: SessionCommand, args: Bundle
        ): ListenableFuture<SessionResult> {
            if (customCommand.customAction == favCommand.customAction) {
                player.currentMediaItem?.mediaId?.let { if (Stations.byId(it) != null) Favourites.toggle(this@RadioService, it) }
                return Futures.immediateFuture(SessionResult(SessionResult.RESULT_SUCCESS))
            }
            return Futures.immediateFuture(SessionResult(SessionResult.RESULT_ERROR_NOT_SUPPORTED))
        }

        private val rootItem = MediaItem.Builder()
            .setMediaId(ROOT)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle("Singapore Radio")
                    .setIsBrowsable(true).setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                    .build()
            ).build()

        override fun onGetLibraryRoot(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, params: LibraryParams?
        ): ListenableFuture<LibraryResult<MediaItem>> =
            BrowseLog.add("root  ${browser.packageName}  suggested=${params?.isSuggested}").let {
            Futures.immediateFuture(
                // Android Auto's "For you" pane asks for a suggestions root (directly, or via the Google app).
                if (params?.isSuggested == true)
                    LibraryResult.ofItem(rootItem.buildUpon().setMediaId(SUGGESTED).build(), params)
                else LibraryResult.ofItem(rootItem, params)
            ) }

        private fun folder(id: String, title: String) = MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder().setTitle(title)
                    .setIsBrowsable(true).setIsPlayable(false)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_FOLDER_RADIO_STATIONS)
                    .build()
            ).build()

        override fun onGetChildren(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, parentId: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val favs = Favourites.stations(this@RadioService)
            BrowseLog.add("list  ${browser.packageName}  $parentId  (favourites: ${favs.size})")
            // The Google app builds Android Auto's "For you" pane from the first-level folders
            // under the normal root, so give it one folder holding exactly our suggestions.
            if (parentId == ROOT && browser.packageName == GOOGLE_APP)
                return Futures.immediateFuture(LibraryResult.ofItemList(listOf(folder(SUGGESTED, "For you")), params))
            // Root folders show up as tabs in Android Auto: Favourites first, then All stations.
            val items = when (parentId) {
                // Android Auto builds its "For you" row from the first tab, so that tab is
                // Favourites, or Recent if nothing is favourited yet.
                ROOT -> when {
                    // Only one tab, so Android Auto has nothing but favourites to build "For you" from.
                    // "All stations" sits as a row at the bottom of the Favourites list instead.
                    favs.isNotEmpty() -> listOf(folder(FAVS, "Favourites"))
                    recents().isNotEmpty() -> listOf(folder(RECENT, "Recent"), folder(ALL, "All stations"))
                    else -> listOf(folder(ALL, "All stations"))
                }
                RECENT -> recents().map { Stations.mediaItem(it) }
                // Favourites, then every other station, in one open list with two headings.
                FAVS -> favs.map { Stations.mediaItem(it, group = "Favourites") } +
                        Stations.all.filter { it !in favs }.map { Stations.mediaItem(it, group = "All stations") }
                SUGGESTED -> suggestions().map { Stations.mediaItem(it) }
                // Favourites first: Android Auto builds "For you" from this folder.
                ALL -> (favs + Stations.all.filter { it !in favs }).map { Stations.mediaItem(it) }
                else -> emptyList()
            }
            return Futures.immediateFuture(LibraryResult.ofItemList(items, params))
        }

        override fun onGetItem(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, mediaId: String
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val st = Stations.byId(mediaId)
            return Futures.immediateFuture(
                if (st != null) LibraryResult.ofItem(Stations.mediaItem(st), null)
                else if (mediaId == ROOT) LibraryResult.ofItem(rootItem, null)
                else if (mediaId == SUGGESTED) LibraryResult.ofItem(folder(SUGGESTED, "For you"), null)
                else if (mediaId == RECENT) LibraryResult.ofItem(folder(RECENT, "Recent"), null)
                else if (mediaId == FAVS) LibraryResult.ofItem(folder(FAVS, "Favourites"), null)
                else if (mediaId == ALL) LibraryResult.ofItem(folder(ALL, "All stations"), null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
            )
        }

        override fun onSearch(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            params: LibraryParams?
        ): ListenableFuture<LibraryResult<Void>> {
            session.notifySearchResultChanged(browser, query, searchResults(query).size, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession, browser: MediaSession.ControllerInfo, query: String,
            page: Int, pageSize: Int, params: LibraryParams?
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> =
            Futures.immediateFuture(
                LibraryResult.ofItemList(searchResults(query).map { Stations.mediaItem(it) }, params)
            )

        private fun searchResults(q: String): List<Station> {
            val hit = Stations.search(q)
            val ql = q.lowercase()
            val rest = Stations.all.filter {
                it != hit && (it.name.lowercase().contains(ql) || it.genre.lowercase().contains(ql))
            }
            return listOfNotNull(hit) + rest
        }

        /** Whatever the car / phone / Assistant asks to play, load all stations so
         *  next/previous (steering-wheel buttons) flip between stations. */
        override fun onSetMediaItems(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>, startIndex: Int, startPositionMs: Long
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val req = mediaItems.getOrNull(startIndex.coerceAtLeast(0)) ?: mediaItems.firstOrNull()
            val st = Stations.byId(req?.mediaId)
                ?: req?.requestMetadata?.searchQuery?.let { Stations.search(it) }
                ?: lastStation()
            return Futures.immediateFuture(playlistStartingAt(st))
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession, controller: MediaSession.ControllerInfo
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> =
            Futures.immediateFuture(playlistStartingAt(lastStation()))
    }

    /** "For you": favourites in your order, then the last station played, topped up to 10. */
    private fun suggestions(): List<Station> {
        val list = LinkedHashSet<Station>()
        list += Favourites.stations(this)
        list += lastStation()
        list += Stations.all
        return list.take(10)
    }

    private fun recents(): List<Station> =
        getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_RECENT, "")!!.split(",").mapNotNull { Stations.byId(it) }

    private fun lastStation(): Station =
        Stations.byId(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_LAST, null))
            ?: Stations.all.first()

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) stopSelf()
    }

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        io.shutdownNow()
        getSharedPreferences(PREFS, MODE_PRIVATE).unregisterOnSharedPreferenceChangeListener(favListener)
        session.release()
        player.release()
        super.onDestroy()
    }
}
