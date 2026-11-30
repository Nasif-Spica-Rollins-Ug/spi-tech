package com.spitech.abbie

import com.spitech.abbie.ui.design.AbbieDesignSystem

import android.Manifest
import android.app.Activity
import android.content.ComponentName
import android.content.Intent
import android.content.pm.PackageManager
import android.database.Cursor
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.MediaStore
import android.view.Gravity
import android.view.View
import android.widget.*
import androidx.documentfile.provider.DocumentFile
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.google.common.util.concurrent.ListenableFuture
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executor
import java.util.concurrent.Executors

class FileManagerActivity : Activity() {
    private data class Track(val uri: Uri, val title: String, val artist: String, val album: String, val duration: Long, val art: Uri? = null)
    private val worker = Executors.newSingleThreadExecutor()
    private val handler = Handler(Looper.getMainLooper())
    private val mainExecutor = Executor { handler.post(it) }
    private val tracks = mutableListOf<Track>()
    private val folderStack = mutableListOf<DocumentFile>()
    private var controller: MediaController? = null
    private var future: ListenableFuture<MediaController>? = null
    private lateinit var root: LinearLayout
    private lateinit var status: TextView
    private lateinit var titleView: TextView
    private lateinit var artistView: TextView
    private lateinit var cover: ImageView
    private lateinit var musicVisualizer: MusicVisualizerView
    private lateinit var seek: SeekBar
    private lateinit var clockView: TextView
    private lateinit var lyricsView: TextView
    private lateinit var listView: LinearLayout
    private lateinit var folderView: LinearLayout
    private lateinit var search: EditText
    private lateinit var categoryRow: LinearLayout
    private var libraryMode = "Songs"
    private var selectedPlaylistName: String? = null
    private val ticker = object : Runnable {
        override fun run() {
            controller?.let { p ->
                if (!seek.isPressed) {
                    val d = p.duration.coerceAtLeast(0)
                    seek.max = d.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    seek.progress = p.currentPosition.coerceAtMost(Int.MAX_VALUE.toLong()).toInt()
                    clockView.text = getString(R.string.abbie_time_position, time(p.currentPosition), time(d))
                }
            }
            if (::musicVisualizer.isInitialized) musicVisualizer.invalidate()
            handler.postDelayed(this, 500)
        }
    }
    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) { updatePlayer(); loadCachedLyrics() }
        override fun onIsPlayingChanged(isPlaying: Boolean) { status.text = if (isPlaying) getString(R.string.abbie_ui_bd465a8c) else getString(R.string.abbie_ui_3590fa1f) }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildUi()
        connect()
        handler.post(ticker)
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) == PackageManager.PERMISSION_GRANTED) scanMusic()
        else requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 701)
    }

    private fun dp(n: Int) = (n * resources.displayMetrics.density).toInt()
    private fun card(parent: LinearLayout = root): LinearLayout {
        val v = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(15), dp(16), dp(15))
            background = AbbieDesignSystem.glassSurface(this@FileManagerActivity, "futuristic", 22f)
            elevation = dp(5).toFloat()
        }
        parent.addView(v, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(13) })
        return v
    }
    private fun text(parent: LinearLayout, value: String, size: Float = 13f, bold: Boolean = false): TextView {
        return TextView(this).apply {
            text = value; textSize = size; setTextColor(AbbieDesignSystem.color(getString(R.string.abbie_ui_bde64e3e), getString(R.string.abbie_ui_64f3831d)))
            if (bold) setTypeface(null, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(7)); parent.addView(this)
        }
    }
    private fun action(parent: LinearLayout, value: String, click: () -> Unit) {
        parent.addView(Button(this).apply {
            text = value; isAllCaps = false; setTextColor(AbbieDesignSystem.color(getString(R.string.abbie_ui_bde64e3e), getString(R.string.abbie_ui_64f3831d)))
            backgroundTintList = null
            background = AbbieDesignSystem.actionSurface(this@FileManagerActivity, "futuristic")
            minHeight = dp(46)
            setOnClickListener { click() }
        }, LinearLayout.LayoutParams(-1, dp(45)).apply { topMargin = dp(5) })
    }

    private fun buildUi() {
        val scroll = ScrollView(this).apply { setBackgroundColor(AbbieDesignSystem.color("background", "futuristic")); isFillViewport = true }
        root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(18), dp(16), dp(26)) }
        scroll.addView(root); setContentView(scroll)
        text(root, "Files & Music  ♫", 27f, true)
        text(root, "Your library · folders · lyrics · sound studio", 12f)
        status = text(root, "Connecting to playback service…", 11f)

        val now = card()
        text(now, "NOW PLAYING", 10f, true)
        cover = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable(GradientDrawable.Orientation.TL_BR, intArrayOf(0xFF39245E.toInt(), 0xFF07566A.toInt())).apply {
                cornerRadius = dp(24).toFloat()
                setStroke(dp(1), AbbieDesignSystem.color("accent", "futuristic"))
            }
            elevation = dp(8).toFloat()
            setImageResource(android.R.drawable.ic_media_play)
            setPadding(dp(48), dp(48), dp(48), dp(48))
        }
        now.addView(cover, LinearLayout.LayoutParams(dp(218), dp(218)).apply { gravity = Gravity.CENTER; topMargin = dp(8); bottomMargin = dp(12) })
        musicVisualizer = MusicVisualizerView(this)
        now.addView(musicVisualizer, LinearLayout.LayoutParams(-1, dp(46)).apply { topMargin = dp(2); bottomMargin = dp(8) })
        titleView = text(now, "Choose a song", 20f, true).apply { gravity = Gravity.CENTER }
        artistView = text(now, "Your music will appear below", 12f).apply { gravity = Gravity.CENTER }
        seek = SeekBar(this).apply {
            progressTintList = android.content.res.ColorStateList.valueOf(AbbieDesignSystem.color("accent", "futuristic"))
            thumbTintList = android.content.res.ColorStateList.valueOf(0xFFEAF8FF.toInt())
            progressBackgroundTintList = android.content.res.ColorStateList.valueOf(0xFF35415B.toInt())
        }
        now.addView(seek, LinearLayout.LayoutParams(-1, dp(38)))
        clockView = text(now, "0:00 / 0:00", 10f).apply { gravity = Gravity.CENTER }
        seek.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(s: SeekBar?, p: Int, u: Boolean) {}
            override fun onStartTrackingTouch(s: SeekBar?) {}
            override fun onStopTrackingTouch(s: SeekBar?) { controller?.seekTo((s?.progress ?: 0).toLong()) }
        })
        val controls = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER }
        listOf("⏮", "▶", "Ⅱ", "⏭").forEachIndexed { i, label ->
            controls.addView(Button(this).apply {
                text = label; isAllCaps = false; textSize = 15f; setTextColor(Color.WHITE)
                backgroundTintList = null
                background = AbbieDesignSystem.actionSurface(this@FileManagerActivity, "futuristic")
                setOnClickListener {
                    when (i) { 0 -> controller?.seekToPreviousMediaItem(); 1 -> controller?.play(); 2 -> controller?.pause(); 3 -> controller?.seekToNextMediaItem() }
                }
            }, LinearLayout.LayoutParams(0, dp(48), 1f).apply { setMargins(dp(2), 0, dp(2), 0) })
        }
        now.addView(controls)
        val tools = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Lyrics", "Equalizer", "Shuffle").forEachIndexed { i, label ->
            tools.addView(Button(this).apply {
                text = label; isAllCaps = false; textSize = 11f; setTextColor(Color.WHITE)
                backgroundTintList = null
                background = AbbieDesignSystem.glassSurface(this@FileManagerActivity, "futuristic", 13f)
                setTextColor(AbbieDesignSystem.color("accent", "futuristic"))
                setOnClickListener { when (i) { 0 -> findLyrics(); 1 -> choosePreset(); 2 -> controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } } }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), dp(7), dp(2), 0) })
        }
        now.addView(tools)

        val folders = card()
        text(folders, "FILE MANAGER", 15f, true)
        text(folders, "Browse folders you choose. Abbie only receives access to the folders you grant.", 12f)
        action(folders, "＋  Choose a folder") { openFolderPicker() }
        folderView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; folders.addView(folderView)

        val library = card()
        text(library, "MUSIC LIBRARY", 15f, true)
        search = EditText(this).apply {
            hint = "Search songs or artists"; setSingleLine(true)
            setTextColor(AbbieDesignSystem.color("text", "futuristic"))
            setHintTextColor(AbbieDesignSystem.color("muted", "futuristic"))
            background = AbbieDesignSystem.glassSurface(this@FileManagerActivity, "futuristic", 14f)
            setPadding(dp(12), 0, dp(12), 0)
            addTextChangedListener(object : android.text.TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, st: Int, c: Int, a: Int) {}
                override fun onTextChanged(s: CharSequence?, st: Int, before: Int, count: Int) { renderTracks(s.toString()) }
                override fun afterTextChanged(s: android.text.Editable?) {}
            })
        }
        library.addView(search, LinearLayout.LayoutParams(-1, dp(48)))
        categoryRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        listOf("Songs", "Artists", "Albums", "Playlists").forEach { mode ->
            categoryRow.addView(Button(this).apply {
                text = mode; isAllCaps = false; textSize = 10f; setTextColor(Color.WHITE)
                backgroundTintList = null
                background = if (mode == libraryMode) AbbieDesignSystem.actionSurface(this@FileManagerActivity, "futuristic")
                    else AbbieDesignSystem.glassSurface(this@FileManagerActivity, "futuristic", 13f)
                setOnClickListener { libraryMode = mode; selectedPlaylistName = null; renderTracks(search.text.toString()) }
            }, LinearLayout.LayoutParams(0, dp(42), 1f).apply { setMargins(dp(2), dp(5), dp(2), dp(5)) })
        }
        library.addView(categoryRow)
        listView = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }; library.addView(listView)
        action(library, "＋  Create playlist") { createPlaylist() }
        action(library, "↻  Rescan music") { scanMusic() }

        val lyrics = card()
        text(lyrics, "LYRICS", 15f, true)
        text(lyrics, "Search available lyric sources. Successful results are saved locally for offline reading.", 12f)
        action(lyrics, "Find lyrics for current track") { findLyrics() }
        action(lyrics, "Search more lyric sites online") {
            val title = currentTitle()
            val artist = currentArtist()
            if (title.isNotBlank()) {
                val query = Uri.encode("$title $artist lyrics")
                try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://www.google.com/search?q=$query"))) }
                catch (_: Exception) { Toast.makeText(this, "No browser is available.", Toast.LENGTH_SHORT).show() }
            } else Toast.makeText(this, "Play a track first.", Toast.LENGTH_SHORT).show()
        }
        lyricsView = text(lyrics, "Lyrics will appear here. Offline copies stay on this phone.", 12f)

        val eq = card()
        text(eq, "SOUND STUDIO", 15f, true)
        text(eq, "Choose a genre-inspired sound profile. Effect availability depends on the phone's audio system.", 12f)
        action(eq, "Choose sound profile") { choosePreset() }
        action(root, "←  Back to Abbie") { finish() }
    }

    private fun connect() {
        val token = SessionToken(this, ComponentName(this, MusicPlaybackService::class.java))
        val f = MediaController.Builder(this, token).buildAsync()
        future = f
        f.addListener({
            try {
                controller = f.get()
                controller?.addListener(listener)
                status.text = getString(R.string.abbie_ui_ecad54a)
                updatePlayer()
            } catch (e: Exception) { status.text = getString(R.string.abbie_playback_connection_failed, e.message ?: getString(R.string.abbie_ui_e3e45123)) }
        }, mainExecutor)
    }

    private fun scanMusic() {
        if (checkSelfPermission(Manifest.permission.READ_EXTERNAL_STORAGE) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.READ_EXTERNAL_STORAGE), 701); return
        }
        status.text = getString(R.string.abbie_ui_27b2b2fd)
        worker.execute {
            val found = mutableListOf<Track>()
            val cols = arrayOf(MediaStore.Audio.Media._ID, MediaStore.Audio.Media.TITLE, MediaStore.Audio.Media.ARTIST,
                MediaStore.Audio.Media.ALBUM, MediaStore.Audio.Media.DURATION, MediaStore.Audio.Media.ALBUM_ID)
            try {
                contentResolver.query(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, cols,
                    MediaStore.Audio.Media.IS_MUSIC + " != 0", null, MediaStore.Audio.Media.TITLE + " COLLATE NOCASE ASC")?.use { c: Cursor ->
                    val id = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
                    val title = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
                    val artist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
                    val album = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
                    val duration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
                    val albumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
                    while (c.moveToNext()) {
                        val songId = c.getLong(id)
                        val uri = Uri.withAppendedPath(MediaStore.Audio.Media.EXTERNAL_CONTENT_URI, songId.toString())
                        val artId = c.getLong(albumId)
                        val art = if (artId > 0) Uri.parse("content://media/external/audio/albumart/$artId") else null
                        found.add(Track(uri, c.getString(title) ?: "Unknown title", c.getString(artist) ?: "Unknown artist",
                            c.getString(album) ?: "", c.getLong(duration), art))
                    }
                }
            } catch (e: Exception) {
                handler.post { status.text = getString(R.string.abbie_music_scan_failed, e.message ?: getString(R.string.abbie_ui_1485540a)) }; return@execute
            }
            handler.post {
                tracks.clear(); tracks.addAll(found)
                status.text = resources.getQuantityString(R.plurals.abbie_tracks_found, tracks.size, tracks.size)
                renderTracks(search.text.toString())
            }
        }
    }

    private fun playlistData(): JSONObject {
        val raw = getSharedPreferences("abbie_music_playlists", MODE_PRIVATE).getString("playlists", "{}")
        return try { JSONObject(raw ?: "{}") } catch (_: Exception) { JSONObject() }
    }

    private fun savePlaylistData(data: JSONObject) {
        getSharedPreferences("abbie_music_playlists", MODE_PRIVATE).edit().putString("playlists", data.toString()).apply()
    }

    private fun createPlaylist(track: Track? = null) {
        val input = EditText(this).apply { hint = "Playlist name"; setSingleLine(true) }
        android.app.AlertDialog.Builder(this)
            .setTitle("Create playlist")
            .setMessage("Give your playlist a name.")
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Create") { _, _ ->
                val name = input.text.toString().trim().take(50)
                if (name.isBlank()) {
                    Toast.makeText(this, "Enter a playlist name.", Toast.LENGTH_SHORT).show()
                } else {
                    val data = playlistData()
                    if (data.has(name)) {
                        Toast.makeText(this, "That playlist already exists.", Toast.LENGTH_SHORT).show()
                    } else {
                        val songs = JSONArray()
                        track?.let { songs.put(it.uri.toString()) }
                        data.put(name, songs)
                        savePlaylistData(data)
                        libraryMode = "Playlists"
                        selectedPlaylistName = null
                        renderTracks(search.text.toString())
                    }
                }
            }.show()
    }

    private fun addTrackToPlaylist(track: Track) {
        val data = playlistData()
        val names = mutableListOf<String>()
        val keys = data.keys()
        while (keys.hasNext()) names.add(keys.next())
        val choices = names.toMutableList().apply { add("＋ Create new playlist") }
        android.app.AlertDialog.Builder(this)
            .setTitle("Add to playlist")
            .setItems(choices.toTypedArray()) { _, which ->
                if (which == names.size) {
                    createPlaylist(track)
                } else {
                    val name = names[which]
                    val songs = data.optJSONArray(name) ?: JSONArray()
                    val uri = track.uri.toString()
                    if ((0 until songs.length()).none { songs.optString(it) == uri }) songs.put(uri)
                    data.put(name, songs)
                    savePlaylistData(data)
                    Toast.makeText(this, "Added to $name.", Toast.LENGTH_SHORT).show()
                }
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun removeTrackFromPlaylist(track: Track) {
        val name = selectedPlaylistName ?: return
        val data = playlistData()
        val old = data.optJSONArray(name) ?: JSONArray()
        val updated = JSONArray()
        for (i in 0 until old.length()) if (old.optString(i) != track.uri.toString()) updated.put(old.optString(i))
        data.put(name, updated)
        savePlaylistData(data)
        renderTracks(search.text.toString())
    }

    private fun renderTracks(filter: String) {
        if (!::listView.isInitialized) return
        listView.removeAllViews()
        val q = filter.trim().lowercase()
        if (::categoryRow.isInitialized) {
            for (i in 0 until categoryRow.childCount) {
                val button = categoryRow.getChildAt(i) as? Button ?: continue
                val selected = button.text.toString() == libraryMode
                button.backgroundTintList = null
                button.background = if (selected) AbbieDesignSystem.actionSurface(this@FileManagerActivity, "futuristic")
                    else AbbieDesignSystem.glassSurface(this@FileManagerActivity, "futuristic", 13f)
                button.setTextColor(if (selected) Color.WHITE else AbbieDesignSystem.color("muted", "futuristic"))
            }
        }
        if (libraryMode == "Artists" || libraryMode == "Albums") {
            val groups = if (libraryMode == "Artists") tracks.groupBy { it.artist.ifBlank { "Unknown artist" } }
                else tracks.groupBy { it.album.ifBlank { "Unknown album" } }
            val filtered = groups.filterKeys { q.isBlank() || it.lowercase().contains(q) }.toSortedMap()
            if (filtered.isEmpty()) { text(listView, "No matching ${libraryMode.lowercase()}.", 11f); return }
            filtered.forEach { (name, songs) ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(10), dp(4), dp(10)) }
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                info.addView(TextView(this).apply { text = name; textSize = 14f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD) })
                info.addView(TextView(this).apply { text = resources.getQuantityString(R.plurals.abbie_music_song_count, songs.size, songs.size); textSize = 10f; setTextColor(AbbieDesignSystem.color(getString(R.string.abbie_ui_1c6c9890), getString(R.string.abbie_ui_64f3831d))) })
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this).apply { text = getString(R.string.abbie_ui_3f3f186d); textSize = 22f; setTextColor(0xFF69CDB8.toInt()) })
                row.setOnClickListener { libraryMode = "Songs"; search.setText(name); renderTracks(name) }
                listView.addView(row)
                listView.addView(View(this).apply { setBackgroundColor(0x665B6F9D.toInt()) }, LinearLayout.LayoutParams(-1, dp(1)))
            }
            return
        }
        if (libraryMode == "Playlists") {
            val data = playlistData()
            val names = mutableListOf<String>()
            val keys = data.keys()
            while (keys.hasNext()) names.add(keys.next())
            names.sorted().filter { q.isBlank() || it.lowercase().contains(q) }.forEach { name ->
                val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(dp(4), dp(10), dp(4), dp(10)) }
                val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
                info.addView(TextView(this).apply { text = getString(R.string.abbie_music_playlist_label, name); textSize = 14f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD) })
                info.addView(TextView(this).apply { text = resources.getQuantityString(R.plurals.abbie_music_saved_track_count, data.optJSONArray(name)?.length() ?: 0, data.optJSONArray(name)?.length() ?: 0); textSize = 10f; setTextColor(Color.LTGRAY) })
                row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
                row.addView(TextView(this).apply { text = getString(R.string.abbie_ui_3f3f186d); textSize = 22f; setTextColor(0xFF69CDB8.toInt()) })
                row.setOnClickListener { selectedPlaylistName = name; libraryMode = "Playlist"; renderTracks("") }
                listView.addView(row)
            }
            if (names.isEmpty()) text(listView, "No playlists yet. Long-press a song and add it to a new playlist.", 11f)
            return
        }
        val playlistUris = if (libraryMode == "Playlist") {
            val data = playlistData()
            val saved = data.optJSONArray(selectedPlaylistName ?: "")
            (0 until (saved?.length() ?: 0)).map { saved!!.optString(it) }.toSet()
        } else null
        val rows = tracks.filter {
            (playlistUris == null || it.uri.toString() in playlistUris) &&
                (q.isBlank() || it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q))
        }
        if (rows.isEmpty()) { text(listView, if (tracks.isEmpty()) "No tracks yet. Allow access and rescan." else "No matching tracks in this view.", 11f); return }
        if (libraryMode == "Playlist") text(listView, getString(R.string.abbie_music_playlist_heading, selectedPlaylistName.orEmpty()), 10f, true)
        rows.take(250).forEach { track ->
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(0, dp(7), 0, dp(7)) }
            val icon = ImageView(this).apply {
                setImageResource(android.R.drawable.ic_media_play); scaleType = ImageView.ScaleType.CENTER_CROP
                track.art?.let { try { setImageURI(it) } catch (_: Exception) {} }
            }
            row.addView(icon, LinearLayout.LayoutParams(dp(46), dp(46)).apply { rightMargin = dp(10) })
            val info = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            info.addView(TextView(this).apply { text = track.title; textSize = 13f; setTextColor(Color.WHITE); setTypeface(null, Typeface.BOLD); maxLines = 1 })
            info.addView(TextView(this).apply { text = getString(R.string.abbie_track_artist_duration, track.artist, time(track.duration)); textSize = 10f; setTextColor(Color.LTGRAY); maxLines = 1 })
            row.addView(info, LinearLayout.LayoutParams(0, -2, 1f))
            row.addView(TextView(this).apply { text = getString(R.string.abbie_ui_b3365d09); textSize = 18f; setTextColor(0xFF69CDB8.toInt()) })
            row.setOnClickListener { if (libraryMode == "Playlist") playSingle(track) else { val index = tracks.indexOf(track); if (index >= 0) playQueue(index) } }
            row.setOnLongClickListener {
                if (libraryMode == "Playlist") removeTrackFromPlaylist(track) else addTrackToPlaylist(track)
                true
            }
            listView.addView(row)
            listView.addView(View(this).apply { setBackgroundColor(Color.rgb(55, 65, 72)) }, LinearLayout.LayoutParams(-1, dp(1)))
        }
    }

    private fun playQueue(index: Int) {
        val p = controller ?: run { status.text = getString(R.string.abbie_ui_13f6a3e3); return }
        p.setMediaItems(tracks.map { it.mediaItem() }, index, 0L)
        p.prepare(); p.play(); updatePlayer()
    }
    private fun playSingle(track: Track) {
        controller?.setMediaItem(track.mediaItem()); controller?.prepare(); controller?.play(); updatePlayer()
    }
    private fun Track.mediaItem(): MediaItem {
        val metadata = MediaMetadata.Builder().setTitle(title).setArtist(artist).setAlbumTitle(album).apply { art?.let { setArtworkUri(it) } }.build()
        return MediaItem.Builder().setUri(uri).setMediaMetadata(metadata).build()
    }

    private fun updatePlayer() {
        val item = controller?.currentMediaItem ?: run {
            titleView.text = getString(R.string.abbie_ui_cdc3c220); artistView.text = getString(R.string.abbie_ui_7661b205); cover.setImageResource(android.R.drawable.ic_media_play); return
        }
        titleView.text = item.mediaMetadata.title?.toString() ?: getString(R.string.abbie_ui_fb943d5a)
        artistView.text = listOfNotNull(item.mediaMetadata.artist?.toString(), item.mediaMetadata.albumTitle?.toString()).joinToString(getString(R.string.abbie_ui_1e3c7b68))
        try { item.mediaMetadata.artworkUri?.let { cover.setImageURI(it) } ?: cover.setImageResource(android.R.drawable.ic_media_play) } catch (_: Exception) {}
        loadCachedLyrics()
    }

    private fun key(title: String, artist: String) = "lyrics_" + Uri.encode((title + "|" + artist).lowercase())
    private fun currentTitle() = controller?.mediaMetadata?.title?.toString().orEmpty()
    private fun currentArtist() = controller?.mediaMetadata?.artist?.toString().orEmpty()
    private fun loadCachedLyrics() {
        val title = currentTitle(); val artist = currentArtist()
        if (title.isBlank() || !::lyricsView.isInitialized) return
        val cached = getSharedPreferences("abbie_offline_lyrics", MODE_PRIVATE).getString(key(title, artist), null)
        if (cached == null) { lyricsView.text = getString(R.string.abbie_ui_28948630); return }
        try {
            val item = JSONObject(cached)
            lyricsView.text = getString(R.string.abbie_lyrics_saved, item.optString(getString(R.string.abbie_ui_1bcf29d8)), item.optString(getString(R.string.abbie_ui_bde64e3e)))
        } catch (_: Exception) { lyricsView.text = getString(R.string.abbie_ui_fca8b77c) }
    }

    private fun findLyrics() {
        val title = currentTitle(); val artist = currentArtist()
        if (title.isBlank()) { Toast.makeText(this, "Play a track first.", Toast.LENGTH_SHORT).show(); return }
        val cacheKey = key(title, artist)
        val cached = getSharedPreferences("abbie_offline_lyrics", MODE_PRIVATE).getString(cacheKey, null)
        if (cached != null) { loadCachedLyrics(); Toast.makeText(this, "Offline lyrics already saved.", Toast.LENGTH_SHORT).show(); return }
        lyricsView.text = getString(R.string.abbie_ui_7149c5)
        val duration = controller?.duration?.takeIf { it > 0 }?.div(1000)
        worker.execute {
            val result = lookupLyrics(title, artist, duration)
            handler.post {
                if (currentTitle() != title || currentArtist() != artist) return@post
                if (result == null) lyricsView.text = getString(R.string.abbie_ui_5059b31f)
                else {
                    val record = JSONObject().put("text", result.first).put("source", result.second).put("savedAt", System.currentTimeMillis())
                    getSharedPreferences("abbie_offline_lyrics", MODE_PRIVATE).edit().putString(cacheKey, record.toString()).apply()
                    lyricsView.text = getString(R.string.abbie_lyrics_saved, result.second, result.first)
                    Toast.makeText(this, "Lyrics saved on this phone.", Toast.LENGTH_LONG).show()
                }
            }
        }
    }

    private fun lookupLyrics(title: String, artist: String, duration: Long?): Pair<String, String>? {
        val t = URLEncoder.encode(title, "UTF-8"); val a = URLEncoder.encode(artist, "UTF-8")
        try {
            val suffix = duration?.let { "&duration=$it" } ?: ""
            val json = JSONObject(httpGet("https://lrclib.net/api/get?track_name=$t&artist_name=$a$suffix"))
            val synced = json.optString("syncedLyrics").takeIf { it.isNotBlank() && it != "null" }
            val plain = json.optString("plainLyrics").takeIf { it.isNotBlank() && it != "null" }
            (synced ?: plain)?.let { return it to "LRCLIB" }
        } catch (_: Exception) {}
        try {
            val array = JSONArray(httpGet("https://lrclib.net/api/search?track_name=$t&artist_name=$a"))
            var best: JSONObject? = null; var bestScore = Int.MIN_VALUE
            for (i in 0 until array.length()) {
                val item = array.optJSONObject(i) ?: continue
                val dur = item.optLong("duration", 0)
                val score = (if (item.optString("trackName").equals(title, true)) 20 else 0) +
                    (if (item.optString("artistName").equals(artist, true)) 20 else 0) +
                    (if (duration != null && dur > 0) (8 - kotlin.math.abs(dur - duration).toInt()).coerceAtLeast(-20) else 0)
                if (score > bestScore) { best = item; bestScore = score }
            }
            best?.let {
                val value = it.optString("syncedLyrics").takeIf { s -> s.isNotBlank() && s != "null" }
                    ?: it.optString("plainLyrics").takeIf { s -> s.isNotBlank() && s != "null" }
                if (!value.isNullOrBlank()) return value to "LRCLIB search"
            }
        } catch (_: Exception) {}
        try {
            val json = JSONObject(httpGet("https://api.lyrics.ovh/v1/$a/$t"))
            val value = json.optString("lyrics")
            if (value.isNotBlank() && value != "null") return value to "Lyrics.ovh"
        } catch (_: Exception) {}
        return null
    }

    private fun httpGet(address: String): String {
        val c = URL(address).openConnection() as HttpURLConnection
        c.requestMethod = "GET"; c.connectTimeout = 9000; c.readTimeout = 12000
        c.setRequestProperty("Accept", "application/json")
        c.setRequestProperty("User-Agent", "Abbie Companion/0.1.0 (https://github.com/Nasif-Spica-Rollins-Ug/spi-tech)")
        try {
            val code = c.responseCode
            if (code == 429) throw IllegalStateException("Provider rate limited the request.")
            if (code !in 200..299) throw IllegalStateException("HTTP $code")
            return c.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally { c.disconnect() }
    }

    private fun choosePreset() {
        val names = arrayOf("Flat", "Hip-Hop", "Rock", "Pop", "Dance", "R&B", "Jazz", "Classical", "Vocal")
        android.app.AlertDialog.Builder(this).setTitle("Sound profile")
            .setSingleChoiceItems(names, names.indexOf(MusicEffects.selectedPreset).coerceAtLeast(0)) { dialog, which ->
                MusicEffects.applyPreset(names[which])
                status.text = getString(R.string.abbie_preset_selected, names[which])
                dialog.dismiss()
            }.setNegativeButton("Close", null).show()
    }

    private fun openFolderPicker() {
        startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT_TREE).addFlags(
            Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_PERSISTABLE_URI_PERMISSION), 702)
    }
    @Deprecated("Legacy result callback supports Android 10")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 702 && resultCode == RESULT_OK) {
            val uri = data?.data ?: return
            val grantedFlags = data.flags
            if (grantedFlags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0) {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION) } catch (_: SecurityException) { }
            }
            if (grantedFlags and Intent.FLAG_GRANT_WRITE_URI_PERMISSION != 0) {
                try { contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_WRITE_URI_PERMISSION) } catch (_: SecurityException) { }
            }
            folderStack.clear()
            DocumentFile.fromTreeUri(this, uri)?.let { folderStack.add(it) }
            renderFolder()
        }
    }
    private fun renderFolder() {
        folderView.removeAllViews()
        val folder = folderStack.lastOrNull() ?: return
        text(folderView, "📁 " + (folder.name ?: "Selected folder"), 12f, true)
        if (folderStack.size > 1) action(folderView, "↑ Parent folder") { folderStack.removeAt(folderStack.lastIndex); renderFolder() }
        val children = try { folder.listFiles().sortedWith(compareByDescending<DocumentFile> { it.isDirectory }.thenBy { it.name ?: "" }) } catch (_: Exception) { emptyList() }
        if (children.isEmpty()) text(folderView, "Folder empty or not readable.", 11f)
        children.take(300).forEach { child ->
            val row = TextView(this).apply {
                text = getString(R.string.abbie_folder_entry, if (child.isDirectory) getString(R.string.abbie_ui_b4156a43) else getString(R.string.abbie_ui_ccaa267a), child.name ?: getString(R.string.abbie_ui_2b7495ff))
                textSize = 12f; setTextColor(Color.WHITE); setPadding(dp(5), dp(10), dp(5), dp(10))
                setOnClickListener {
                    if (child.isDirectory) { folderStack.add(child); renderFolder() }
                    else if ((child.type ?: "").startsWith("audio/")) playSingle(Track(child.uri, child.name ?: "Audio file", "Folder", folder.name ?: "", 0))
                    else try { startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(child.uri, child.type).addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)) } catch (_: Exception) { Toast.makeText(this@FileManagerActivity, "No app can open this file.", Toast.LENGTH_SHORT).show() }
                }
            }
            folderView.addView(row)
        }
    }
    private fun time(ms: Long): String {
        val s = (ms.coerceAtLeast(0) / 1000).toInt()
        return "%d:%02d".format(s / 60, s % 60)
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == 701) {
            if (grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) scanMusic()
            else status.text = getString(R.string.abbie_ui_da7553ba)
        }
    }
    override fun onDestroy() {
        handler.removeCallbacks(ticker)
        controller?.removeListener(listener)
        future?.let { try { MediaController.releaseFuture(it) } catch (_: Exception) {} }
        worker.shutdownNow()
        super.onDestroy()
    }
}
