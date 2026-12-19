package com.vybe.player

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaMetadataRetriever
import android.os.Environment
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import java.io.File
import java.net.URL

data class Track(val path: String, val title: String, val artist: String, val playlist: String, val modified: Long)

/** Biblioteca: as subpastas de Music/VYBE sao as playlists (igual ao VYBE Player do computador). */
object Library {
    val ALL_FORMATS = listOf("mp3", "m4a", "aac", "ogg", "opus", "wav", "flac")
    const val NO_PLAYLIST = "Sem playlist"
    private val covers = LruCache<String, Bitmap>(60)
    private val web = LruCache<String, Bitmap>(80)

    fun root(ctx: Context): File {
        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: ctx.filesDir
        return File(base, "VYBE").also { it.mkdirs() }
    }

    fun videoRoot(ctx: Context): File {
        val base = ctx.getExternalFilesDir(Environment.DIRECTORY_MOVIES) ?: ctx.filesDir
        return File(base, "VYBE").also { it.mkdirs() }
    }

    fun scan(ctx: Context): List<Track> {
        val root = root(ctx)
        val enabled = ALL_FORMATS.toSet() - Prefs.ignoredFormats(ctx)
        val files = root.walkTopDown().maxDepth(2)
            .filter { it.isFile && it.extension.lowercase() in enabled }
            .sortedBy { it.path }
            .toList()
        val tracks = files.map { file ->
            val playlist = if (file.parentFile == root) NO_PLAYLIST else file.parentFile!!.name
            var title = file.nameWithoutExtension.replace(Regex("^\\d+ - "), "")
            var artist = ""
            val retriever = MediaMetadataRetriever()
            try {
                retriever.setDataSource(file.path)
                retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_TITLE)
                    ?.takeIf { it.isNotBlank() }?.let { title = it }
                artist = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_ARTIST) ?: ""
            } catch (_: Exception) {
            } finally {
                retriever.release()
            }
            Track(file.path, title, artist, playlist, file.lastModified())
        }
        return tracks.groupBy { it.playlist }
            .toSortedMap(compareBy<String> { if (it == NO_PLAYLIST) 0 else 1 }.thenBy { it.lowercase() })
            .flatMap { (name, list) -> sortTracks(ctx, name, list) }
    }

    private fun sortTracks(ctx: Context, playlist: String, list: List<Track>): List<Track> =
        when (Prefs.sortMode(ctx, playlist)) {
            "az" -> list.sortedBy { it.title.lowercase() }
            "za" -> list.sortedByDescending { it.title.lowercase() }
            "recent" -> list.sortedByDescending { it.modified }
            "old" -> list.sortedBy { it.modified }
            "reverse" -> list.reversed()
            "custom" -> {
                val order = Prefs.order(ctx, playlist)
                list.sortedBy { val i = order.indexOf(File(it.path).name); if (i < 0) Int.MAX_VALUE else i }
            }
            else -> list
        }

    fun deleteTrack(path: String) { File(path).delete() }

    fun deletePlaylist(ctx: Context, name: String) { File(root(ctx), name).deleteRecursively() }

    fun renamePlaylist(ctx: Context, old: String, new: String): Boolean {
        val clean = new.replace(Regex("[\\\\/:*?\"<>|]"), "").trim()
        if (clean.isBlank() || clean == old) return false
        val destination = File(root(ctx), clean)
        if (destination.exists()) return false
        val ok = File(root(ctx), old).renameTo(destination)
        if (ok) Prefs.moveKeys(ctx, old, clean)
        return ok
    }

    /** Capa embutida no arquivo (o yt-dlp grava a miniatura dentro do MP3). */
    fun cover(path: String, side: Int = 256): ImageBitmap? {
        val key = "$path#$side"
        covers.get(key)?.let { return it.asImageBitmap() }
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(path)
            val bytes = retriever.embeddedPicture ?: return null
            val bitmap = scaled(BitmapFactory.decodeByteArray(bytes, 0, bytes.size) ?: return null, side)
            covers.put(key, bitmap)
            bitmap.asImageBitmap()
        } catch (_: Exception) {
            null
        } finally {
            retriever.release()
        }
    }

    /** Imagem da internet (miniaturas da busca). */
    fun webImage(url: String): ImageBitmap? {
        web.get(url)?.let { return it.asImageBitmap() }
        return try {
            val connection = URL(url).openConnection().apply { connectTimeout = 8000; readTimeout = 8000 }
            val bitmap = connection.getInputStream().use { BitmapFactory.decodeStream(it) } ?: return null
            val small = scaled(bitmap, 320)
            web.put(url, small)
            small.asImageBitmap()
        } catch (_: Exception) {
            null
        }
    }

    private fun scaled(full: Bitmap, side: Int): Bitmap {
        val scale = side.toFloat() / maxOf(full.width, full.height)
        return if (scale < 1f) {
            Bitmap.createScaledBitmap(full, (full.width * scale).toInt(), (full.height * scale).toInt(), true)
        } else full
    }
}
