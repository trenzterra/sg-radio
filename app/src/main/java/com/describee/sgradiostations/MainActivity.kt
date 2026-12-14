package com.describee.sgradiostations

import android.Manifest
import android.annotation.SuppressLint
import android.content.ComponentName
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import androidx.recyclerview.widget.GridLayoutManager
import androidx.recyclerview.widget.ItemTouchHelper
import androidx.recyclerview.widget.RecyclerView
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.MoreExecutors
import java.io.FileOutputStream

class MainActivity : AppCompatActivity() {

    private sealed class Row {
        data class Header(val title: String, val hint: String?) : Row()
        data class Tile(val st: Station, val fav: Boolean) : Row()
    }

    private var controllerFuture: ListenableFuture<MediaController>? = null
    private var controller: MediaController? = null
    private val rows = mutableListOf<Row>()
    private lateinit var adapter: Adapter
    private lateinit var touch: ItemTouchHelper
    private lateinit var npTitle: TextView
    private lateinit var npSub: TextView
    private lateinit var npArt: ImageView
    private lateinit var npButton: TextView
    private var playingId: String? = null
    private var pendingLogoFor: String? = null

    private val bg = Color.parseColor("#101114")
    private val card = Color.parseColor("#1C1D22")
    private fun dp(v: Int) = TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, v.toFloat(), resources.displayMetrics).toInt()

    private val pickLogo = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        val id = pendingLogoFor ?: return@registerForActivityResult
        if (uri != null) saveLogo(id, uri)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        Stations.init(this)
        window.statusBarColor = bg
        window.navigationBarColor = card
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContentView(buildUi())
        rebuildRows()
    }

    // ---------- Layout ----------

    private fun buildUi(): View {
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(bg) }
        ViewCompat.setOnApplyWindowInsetsListener(root) { v, insets ->
            val i = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            v.setPadding(0, i.top, 0, i.bottom); insets
        }
        root.addView(TextView(this).apply {
            text = "SG Radio"; setTextColor(Color.WHITE); textSize = 26f; paint.isFakeBoldText = true
            setPadding(dp(20), dp(18), dp(20), dp(4))
            setOnLongClickListener {
                val log = BrowseLog.dump()
                androidx.appcompat.app.AlertDialog.Builder(this@MainActivity)
                    .setTitle("Android Auto log")
                    .setMessage(log)
                    .setPositiveButton("Copy") { _, _ ->
                        (getSystemService(CLIPBOARD_SERVICE) as android.content.ClipboardManager)
                            .setPrimaryClip(android.content.ClipData.newPlainText("log", log))
                    }
                    .setNegativeButton("Close", null).show()
                true
            }
        })

        adapter = Adapter()
        val rv = RecyclerView(this).apply {
            setPadding(dp(10), 0, dp(10), dp(10)); clipToPadding = false
            layoutManager = GridLayoutManager(this@MainActivity, 2).apply {
                spanSizeLookup = object : GridLayoutManager.SpanSizeLookup() {
                    override fun getSpanSize(p: Int) = if (rows[p] is Row.Header) 2 else 1
                }
            }
            adapter = this@MainActivity.adapter
        }
        touch = ItemTouchHelper(DragCallback()).also { it.attachToRecyclerView(rv) }
        root.addView(rv, LinearLayout.LayoutParams(-1, 0, 1f))

        val bar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(card); setPadding(dp(14), dp(10), dp(14), dp(10))
        }
        npArt = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP; clipToOutline = true
            background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(Color.DKGRAY) }
        }
        bar.addView(npArt, LinearLayout.LayoutParams(dp(52), dp(52)))
        val texts = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(12), 0, dp(8), 0) }
        npTitle = TextView(this).apply { setTextColor(Color.WHITE); textSize = 16f; maxLines = 1; paint.isFakeBoldText = true; text = "Tap a station" }
        npSub = TextView(this).apply { setTextColor(Color.parseColor("#A0A3AD")); textSize = 13f; maxLines = 2 }
        texts.addView(npTitle); texts.addView(npSub)
        bar.addView(texts, LinearLayout.LayoutParams(0, -2, 1f))
        npButton = TextView(this).apply {
            text = "▶"; textSize = 22f; setTextColor(Color.BLACK); gravity = Gravity.CENTER
            background = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(Color.WHITE) }
            setOnClickListener { controller?.let { c ->
                if (c.isPlaying || c.playWhenReady) c.pause() else { c.prepare(); c.play() } } }
        }
        bar.addView(npButton, LinearLayout.LayoutParams(dp(52), dp(52)))
        root.addView(bar)
        return root
    }

    private fun rebuildRows() {
        rows.clear()
        val favs = Favourites.stations(this)
        if (favs.isNotEmpty()) {
            rows += Row.Header("Favourites", if (favs.size > 1) "Drag ≡ to reorder" else null)
            favs.forEach { rows += Row.Tile(it, true) }
            rows += Row.Header("All stations", null)
            Stations.all.filter { it !in favs }.forEach { rows += Row.Tile(it, false) }
        } else {
            rows += Row.Header("All stations", "Tap ☆ to add favourites · long-press for more")
            Stations.all.forEach { rows += Row.Tile(it, false) }
        }
        adapter.notifyDataSetChanged()
    }

    // ---------- Adapter ----------

    private inner class Holder(v: View) : RecyclerView.ViewHolder(v)

    private inner class Adapter : RecyclerView.Adapter<Holder>() {
        override fun getItemCount() = rows.size
        override fun getItemViewType(p: Int) = if (rows[p] is Row.Header) 0 else 1

        override fun onCreateViewHolder(parent: ViewGroup, type: Int): Holder =
            if (type == 0) Holder(LinearLayout(this@MainActivity).apply {
                orientation = LinearLayout.HORIZONTAL; gravity = Gravity.BOTTOM
                setPadding(dp(8), dp(14), dp(8), dp(4))
                layoutParams = RecyclerView.LayoutParams(-1, -2)
                addView(TextView(context).apply { setTextColor(Color.WHITE); textSize = 17f; paint.isFakeBoldText = true })
                addView(TextView(context).apply { setTextColor(Color.parseColor("#80838C")); textSize = 12f; setPadding(dp(10), 0, 0, dp(2)) })
            })
            else Holder(FrameLayout(this@MainActivity).apply {
                layoutParams = RecyclerView.LayoutParams(-1, dp(128)).apply { setMargins(dp(6), dp(6), dp(6), dp(6)) }
            })

        @SuppressLint("ClickableViewAccessibility")
        override fun onBindViewHolder(h: Holder, p: Int) {
            when (val r = rows[p]) {
                is Row.Header -> {
                    val l = h.itemView as LinearLayout
                    (l.getChildAt(0) as TextView).text = r.title
                    (l.getChildAt(1) as TextView).text = r.hint ?: ""
                }
                is Row.Tile -> bindTile(h, r)
            }
        }
    }

    @SuppressLint("ClickableViewAccessibility")
    private fun bindTile(h: Holder, r: Row.Tile) {
        val st = r.st
        val f = h.itemView as FrameLayout
        f.removeAllViews()
        f.background = GradientDrawable().apply {
            cornerRadius = dp(14).toFloat(); setColor(st.color)
            if (st.id == playingId) setStroke(dp(4), Color.WHITE)
        }
        f.setOnClickListener { play(st) }
        f.setOnLongClickListener { showMenu(it, st); true }

        // Custom logo (if the user picked one) in the top-left corner.
        if (Stations.hasLogo(st.id)) {
            f.addView(ImageView(this).apply {
                setImageBitmap(BitmapFactory.decodeFile(Stations.logoFile(st.id)!!.path))
                scaleType = ImageView.ScaleType.FIT_CENTER; clipToOutline = true
                background = GradientDrawable().apply { cornerRadius = dp(8).toFloat(); setColor(Color.WHITE) }
            }, FrameLayout.LayoutParams(dp(44), dp(44)).apply { setMargins(dp(12), dp(12), 0, 0) })
        }

        // Star + drag handle, top-right.
        val icons = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        if (r.fav && Favourites.ids(this).size > 1) {
            icons.addView(TextView(this).apply {
                text = "≡"; textSize = 24f; setTextColor(Color.WHITE); setPadding(dp(8), 0, dp(8), dp(4))
                setOnTouchListener { _, e ->
                    if (e.actionMasked == MotionEvent.ACTION_DOWN) touch.startDrag(h); false
                }
            })
        }
        icons.addView(TextView(this).apply {
            text = if (r.fav) "★" else "☆"; textSize = 22f; setTextColor(Color.WHITE)
            setPadding(dp(8), 0, dp(10), dp(4))
            setOnClickListener { Favourites.toggle(this@MainActivity, st.id); rebuildRows() }
        })
        f.addView(icons, FrameLayout.LayoutParams(-2, -2).apply { gravity = Gravity.TOP or Gravity.END; topMargin = dp(6) })

        // Station name big, frequency small.
        val inner = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(14), 0, dp(14), dp(12)) }
        inner.addView(TextView(this).apply {
            text = st.name; textSize = 20f; setTextColor(Color.WHITE); paint.isFakeBoldText = true; maxLines = 2
        })
        inner.addView(TextView(this).apply {
            text = "${st.freq} FM · ${st.genre}"; textSize = 12f; maxLines = 1
            setTextColor(Color.argb(215, 255, 255, 255))
        })
        f.addView(inner, FrameLayout.LayoutParams(-1, -2).apply { gravity = Gravity.BOTTOM })
    }

    private fun showMenu(anchor: View, st: Station) {
        val fav = Favourites.isFav(this, st.id)
        PopupMenu(this, anchor).apply {
            menu.add(0, 1, 0, if (fav) "Remove from favourites" else "Add to favourites")
            menu.add(0, 2, 1, "Set logo from photos")
            if (Stations.hasLogo(st.id)) menu.add(0, 3, 2, "Remove custom logo")
            setOnMenuItemClickListener {
                when (it.itemId) {
                    1 -> { Favourites.toggle(this@MainActivity, st.id); rebuildRows() }
                    2 -> { pendingLogoFor = st.id
                        pickLogo.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
                    3 -> { Stations.logoFile(st.id)?.delete(); logoChanged(st.id) }
                }
                true
            }
        }.show()
    }

    // ---------- Drag to reorder favourites ----------

    private inner class DragCallback : ItemTouchHelper.Callback() {
        override fun isLongPressDragEnabled() = false
        override fun isItemViewSwipeEnabled() = false
        override fun getMovementFlags(rv: RecyclerView, vh: RecyclerView.ViewHolder): Int {
            val r = rows.getOrNull(vh.bindingAdapterPosition)
            val dirs = ItemTouchHelper.UP or ItemTouchHelper.DOWN or ItemTouchHelper.LEFT or ItemTouchHelper.RIGHT
            return makeMovementFlags(if (r is Row.Tile && r.fav) dirs else 0, 0)
        }
        override fun canDropOver(rv: RecyclerView, cur: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder) =
            (rows.getOrNull(target.bindingAdapterPosition) as? Row.Tile)?.fav == true
        override fun onMove(rv: RecyclerView, vh: RecyclerView.ViewHolder, target: RecyclerView.ViewHolder): Boolean {
            val from = vh.bindingAdapterPosition; val to = target.bindingAdapterPosition
            if ((rows.getOrNull(to) as? Row.Tile)?.fav != true) return false
            val item = rows.removeAt(from); rows.add(to, item)
            adapter.notifyItemMoved(from, to)
            return true
        }
        override fun onSwiped(vh: RecyclerView.ViewHolder, dir: Int) {}
        override fun onSelectedChanged(vh: RecyclerView.ViewHolder?, state: Int) {
            super.onSelectedChanged(vh, state)
            if (state == ItemTouchHelper.ACTION_STATE_DRAG) vh?.itemView?.apply { scaleX = 1.05f; scaleY = 1.05f; alpha = 0.9f }
        }
        override fun clearView(rv: RecyclerView, vh: RecyclerView.ViewHolder) {
            super.clearView(rv, vh)
            vh.itemView.apply { scaleX = 1f; scaleY = 1f; alpha = 1f }
            Favourites.save(this@MainActivity, rows.filterIsInstance<Row.Tile>().filter { it.fav }.map { it.st.id })
        }
    }

    // ---------- Custom logos ----------

    private fun saveLogo(id: String, uri: Uri) {
        try {
            val opts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
            var sample = 1
            while (opts.outWidth / sample > 1200 || opts.outHeight / sample > 1200) sample *= 2
            val src = contentResolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = sample })
            } ?: return
            // Fit the picture inside a white square so any logo shape looks tidy in the car.
            val size = 320; val pad = 20
            val out = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c = Canvas(out); c.drawColor(Color.WHITE)
            val scale = minOf((size - 2f * pad) / src.width, (size - 2f * pad) / src.height)
            val w = src.width * scale; val hgt = src.height * scale
            c.drawBitmap(src, Rect(0, 0, src.width, src.height),
                RectF((size - w) / 2, (size - hgt) / 2, (size + w) / 2, (size + hgt) / 2),
                Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
            FileOutputStream(Stations.logoFile(id)!!).use { out.compress(Bitmap.CompressFormat.PNG, 100, it) }
            logoChanged(id)
        } catch (e: Exception) {
            Toast.makeText(this, "Couldn't use that image", Toast.LENGTH_SHORT).show()
        }
    }

    private fun logoChanged(id: String) {
        Stations.invalidate(id)
        getSharedPreferences(RadioService.PREFS, MODE_PRIVATE).edit()
            .putLong("logo_ver", System.currentTimeMillis()).apply()
        adapter.notifyDataSetChanged()
        refresh()
    }

    // ---------- Playback ----------

    private fun play(st: Station) {
        val c = controller ?: return
        c.setMediaItem(Stations.mediaItem(st))
        c.prepare(); c.play()
    }

    override fun onStart() {
        super.onStart()
        val token = SessionToken(this, ComponentName(this, RadioService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        controllerFuture = f
        f.addListener({
            controller = f.get().also { c ->
                c.addListener(object : Player.Listener {
                    override fun onEvents(player: Player, events: Player.Events) = refresh()
                })
            }
            refresh()
        }, MoreExecutors.directExecutor())
    }

    override fun onStop() {
        controllerFuture?.let { MediaController.releaseFuture(it) }
        controller = null
        super.onStop()
    }

    private fun refresh() {
        val c = controller ?: return
        val id = c.currentMediaItem?.mediaId
        if (id != playingId) { playingId = id; adapter.notifyDataSetChanged() }
        val st = Stations.byId(id) ?: return
        val live = c.mediaMetadata.extras?.getString("np")
        npTitle.text = st.name
        npSub.text = when {
            c.playbackState == Player.STATE_BUFFERING -> "Connecting…"
            c.playerError != null -> "Reconnecting…"
            live != null -> "♪ $live"
            else -> "${st.freq} FM · ${st.genre}"
        }
        npArt.setImageBitmap(Stations.artwork(st).let { BitmapFactory.decodeByteArray(it, 0, it.size) })
        npButton.text = if (c.isPlaying || c.playWhenReady) "❚❚" else "▶"
    }
}
