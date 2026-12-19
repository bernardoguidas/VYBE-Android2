package com.vybe.player

import android.app.Application
import android.content.ComponentName
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import com.yausername.youtubedl_android.YoutubeDL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Collections

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val context: Application get() = getApplication()

    var tracks by mutableStateOf<List<Track>>(emptyList()); private set
    var selectedPlaylist by mutableStateOf("Todas")
    val playlists: List<String> get() = tracks.map { it.playlist }.distinct()
    val shown: List<Track> get() = if (selectedPlaylist == "Todas") tracks else tracks.filter { it.playlist == selectedPlaylist }
    val sortMode: String get() = if (selectedPlaylist == "Todas") "original" else Prefs.sortMode(context, selectedPlaylist).also { sortVersion }
    private var sortVersion by mutableIntStateOf(0)

    var current by mutableStateOf<Track?>(null); private set
    var isPlaying by mutableStateOf(false); private set
    var shuffle by mutableStateOf(false); private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF); private set
    var position by mutableLongStateOf(0L); private set
    var duration by mutableLongStateOf(0L); private set

    var wallpaper by mutableStateOf(Prefs.wallpaper(context)); private set
    var ignoredFormats by mutableStateOf(Prefs.ignoredFormats(context)); private set
    var cookiesInstalled by mutableStateOf(cookiesFile().isFile); private set
    var updateStatus by mutableStateOf(""); private set

    private var controller: MediaController? = null

    private val listener = object : Player.Listener {
        override fun onIsPlayingChanged(isPlaying: Boolean) { this@MainViewModel.isPlaying = isPlaying }
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            current = tracks.firstOrNull { it.path == mediaItem?.mediaId }
        }
        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) { shuffle = shuffleModeEnabled }
        override fun onRepeatModeChanged(repeatMode: Int) { repeat = repeatMode }
    }

    init {
        val token = SessionToken(context, ComponentName(context, PlaybackService::class.java))
        val future = MediaController.Builder(context, token).buildAsync()
        future.addListener({
            controller = future.get().also { it.addListener(listener) }
        }, ContextCompat.getMainExecutor(context))

        refresh()
        viewModelScope.launch {
            DownloadState.running.collect { running -> if (!running) refresh() }
        }
        viewModelScope.launch {
            while (true) {
                controller?.let {
                    position = it.currentPosition.coerceAtLeast(0L)
                    duration = it.duration.takeIf { d -> d != C.TIME_UNSET } ?: 0L
                }
                delay(500)
            }
        }
    }

    fun refresh() {
        viewModelScope.launch {
            tracks = withContext(Dispatchers.IO) { Library.scan(context) }
            sortVersion++
            if (selectedPlaylist != "Todas" && selectedPlaylist !in playlists) selectedPlaylist = "Todas"
        }
    }

    // ---------- reproducao ----------

    private fun item(track: Track) = MediaItem.Builder()
        .setMediaId(track.path)
        .setUri(Uri.fromFile(File(track.path)))
        .setMediaMetadata(MediaMetadata.Builder().setTitle(track.title).setArtist(track.artist).build())
        .build()

    fun play(list: List<Track>, index: Int, shuffleOn: Boolean? = null) {
        val c = controller ?: return
        if (list.isEmpty()) return
        shuffleOn?.let { c.shuffleModeEnabled = it }
        c.setMediaItems(list.map { item(it) }, index, 0L)
        c.prepare()
        c.play()
        current = list[index]
    }

    fun playAll(shuffleOn: Boolean) {
        val list = shown
        if (list.isEmpty()) return
        play(list, if (shuffleOn) list.indices.random() else 0, shuffleOn)
    }

    fun playNext(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) play(listOf(track), 0) else c.addMediaItem(c.currentMediaItemIndex + 1, item(track))
    }

    fun addToQueue(track: Track) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) play(listOf(track), 0) else c.addMediaItem(item(track))
    }

    fun togglePlay() { controller?.let { if (it.isPlaying) it.pause() else it.play() } }
    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    fun seekFraction(fraction: Float) { if (duration > 0) controller?.seekTo((fraction * duration).toLong()) }
    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }
    fun cycleRepeat() {
        controller?.let {
            it.repeatMode = when (it.repeatMode) {
                Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
                Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
                else -> Player.REPEAT_MODE_OFF
            }
        }
    }

    // ---------- biblioteca: apagar, ordem, playlists ----------

    private fun removeFromQueue(path: String) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) {
            if (c.getMediaItemAt(i).mediaId == path) c.removeMediaItem(i)
        }
        if (c.mediaItemCount == 0) current = null
    }

    fun deleteTrack(track: Track) {
        removeFromQueue(track.path)
        viewModelScope.launch {
            withContext(Dispatchers.IO) { Library.deleteTrack(track.path) }
            refresh()
        }
    }

    fun deletePlaylist(name: String) {
        tracks.filter { it.playlist == name }.forEach { removeFromQueue(it.path) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { Library.deletePlaylist(context, name) }
            selectedPlaylist = "Todas"
            refresh()
        }
    }

    /** Devolve false se o nome ja existe ou e invalido. */
    fun renamePlaylist(old: String, new: String, onResult: (Boolean) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) { Library.renamePlaylist(context, old, new) }
            if (ok) {
                selectedPlaylist = new.replace(Regex("[\\\\/:*?\"<>|]"), "").trim()
                refresh()
            }
            onResult(ok)
        }
    }

    fun setSort(playlist: String, mode: String) {
        Prefs.setSortMode(context, playlist, mode)
        refresh()
    }

    /** "Inverter ordem": alterna entre a ordem original e a invertida. */
    fun toggleReverse(playlist: String) {
        setSort(playlist, if (Prefs.sortMode(context, playlist) == "reverse") "original" else "reverse")
    }

    fun moveTrack(track: Track, delta: Int) {
        val names = tracks.filter { it.playlist == track.playlist }.map { File(it.path).name }.toMutableList()
        val from = names.indexOf(File(track.path).name)
        val to = from + delta
        if (from < 0 || to < 0 || to >= names.size) return
        Collections.swap(names, from, to)
        Prefs.setOrder(context, track.playlist, names)
        Prefs.setSortMode(context, track.playlist, "custom")
        refresh()
    }

    // ---------- configuracoes ----------

    fun setWallpaperEnabled(value: Boolean) { wallpaper = value; Prefs.setWallpaper(context, value) }

    fun setFormatEnabled(format: String, enabled: Boolean) {
        ignoredFormats = if (enabled) ignoredFormats - format else ignoredFormats + format
        Prefs.setIgnoredFormats(context, ignoredFormats)
        refresh()
    }

    private fun cookiesFile() = File(context.filesDir, "cookies.txt")

    fun importCookies(uri: Uri) {
        try {
            context.contentResolver.openInputStream(uri)?.use { input ->
                cookiesFile().outputStream().use { input.copyTo(it) }
            }
            updateStatus = "cookies.txt importado."
        } catch (e: Exception) {
            updateStatus = "Nao consegui importar: ${e.message}"
        }
        cookiesInstalled = cookiesFile().isFile
    }

    fun removeCookies() {
        cookiesFile().delete()
        cookiesInstalled = false
        updateStatus = "cookies.txt removido."
    }

    fun updateYtDlp() {
        updateStatus = "Atualizando o yt-dlp..."
        viewModelScope.launch {
            updateStatus = withContext(Dispatchers.IO) {
                try {
                    val status = YoutubeDL.getInstance().updateYoutubeDL(context)
                    "yt-dlp: ${status ?: "ja esta na versao mais recente"}"
                } catch (e: Exception) {
                    "Falha ao atualizar: ${e.message}"
                }
            }
        }
    }

    override fun onCleared() {
        controller?.removeListener(listener)
        controller?.release()
        super.onCleared()
    }
}
