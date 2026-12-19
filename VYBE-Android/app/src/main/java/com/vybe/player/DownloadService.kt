package com.vybe.player

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.ContentValues
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.provider.MediaStore
import androidx.core.app.NotificationCompat
import com.yausername.youtubedl_android.YoutubeDL
import com.yausername.youtubedl_android.YoutubeDLRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

/** Estado do download, observado pela tela "Baixar". */
object DownloadState {
    val log = MutableStateFlow<List<String>>(emptyList())
    val running = MutableStateFlow(false)
    val progress = MutableStateFlow(0f)
    fun add(line: String) = log.update { (it + line).takeLast(300) }
}

/** Roda o yt-dlp em primeiro plano para o Android nao matar o download com a tela apagada. */
class DownloadService : Service() {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_CANCEL) {
            try { YoutubeDL.getInstance().destroyProcessById(PROCESS_ID) } catch (_: Exception) {}
            DownloadState.add("Download cancelado.")
            return START_NOT_STICKY
        }
        val target = intent?.getStringExtra(EXTRA_URL)?.trim().orEmpty()
        if (target.isEmpty() || DownloadState.running.value) return START_NOT_STICKY
        val whole = intent!!.getBooleanExtra(EXTRA_WHOLE, false)
        val subfolder = intent.getBooleanExtra(EXTRA_SUBFOLDER, true)
        val format = intent.getStringExtra(EXTRA_FORMAT) ?: "mp3"
        val quality = intent.getIntExtra(EXTRA_QUALITY, 192)

        startAsForeground()
        DownloadState.running.value = true
        DownloadState.progress.value = 0f
        scope.launch {
            try {
                runDownload(target, whole, subfolder, format, quality)
            } finally {
                DownloadState.running.value = false
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_NOT_STICKY
    }

    private suspend fun runDownload(target: String, whole: Boolean, subfolder: Boolean, format: String, quality: Int) {
        DownloadState.add("Iniciando...")
        while (!Boot.ready && Boot.error == null) delay(200)
        Boot.error?.let { DownloadState.add("Erro ao iniciar o yt-dlp: $it"); return }

        val isVideo = format == "mp4"
        val outRoot = if (isVideo) Library.videoRoot(this) else Library.root(this)
        val before = if (isVideo) outRoot.walkTopDown().filter { it.isFile }.map { it.absolutePath }.toSet() else emptySet()
        val base = outRoot.absolutePath
        val template = when {
            whole && subfolder -> "$base/%(playlist_title)s/%(playlist_index)03d - %(title)s.%(ext)s"
            whole -> "$base/%(playlist_index)03d - %(title)s.%(ext)s"
            else -> "$base/%(title)s.%(ext)s"
        }
        try {
            val request = YoutubeDLRequest(target).apply {
                if (isVideo) {
                    val height = quality
                    addOption("-f", if (height > 0) "bv*[height<=$height]+ba/b[height<=$height]/bv*+ba/b" else "bv*+ba/b")
                    addOption("-S", "res,vcodec:h264,acodec:m4a")
                    addOption("--merge-output-format", "mp4")
                    addOption("--add-metadata")
                } else {
                    addOption("-f", "bestaudio/best")
                    addOption("-x")
                    addOption("--audio-format", "mp3")
                    addOption("--audio-quality", "${quality}K")
                    addOption("--embed-thumbnail")
                    addOption("--convert-thumbnails", "jpg")
                    addOption("--add-metadata")
                }
                addOption("--ignore-errors")
                addOption("--no-mtime")
                addOption(if (whole) "--yes-playlist" else "--no-playlist")
                addOption("-o", template)
                File(filesDir, "cookies.txt").takeIf { it.isFile }?.let { addOption("--cookies", it.absolutePath) }
            }
            val label = if (isVideo) (if (quality > 0) "MP4 ${quality}p" else "MP4 qualidade maxima") else "MP3 ${quality} kbps"
            DownloadState.add("Baixando ($label): $target")
            YoutubeDL.getInstance().execute(request, PROCESS_ID, callback = { progress, _, line ->
                if (progress >= 0f) DownloadState.progress.value = (progress / 100f).coerceIn(0f, 1f)
                if (line.isNotBlank()) DownloadState.add(line.trim())
            })
            DownloadState.progress.value = 1f
            if (isVideo) {
                val saved = outRoot.walkTopDown()
                    .filter { it.isFile && it.extension.equals("mp4", true) && it.absolutePath !in before }
                    .toList()
                val exported = saved.count { exportVideo(it, outRoot) }
                DownloadState.add(
                    if (exported > 0) "Concluido. $exported video(s) salvo(s) na galeria, em Filmes/VYBE."
                    else "Concluido. Videos em: ${outRoot.absolutePath}",
                )
            } else {
                DownloadState.add("Concluido. As musicas ja aparecem na aba Player.")
            }
        } catch (e: Exception) {
            val message = e.message ?: e.toString()
            DownloadState.add("ERRO: ${message.take(600)}")
            if (message.contains("Sign in to confirm", true) || message.contains("not a bot", true)) {
                DownloadState.add(">>> O YouTube pediu login. Em Config, importe um cookies.txt do YouTube e tente de novo.")
            }
        }
    }

    /** Copia o MP4 para Filmes/VYBE (galeria do celular) e apaga a copia interna. */
    private fun exportVideo(file: File, root: File): Boolean {
        if (Build.VERSION.SDK_INT < 29) return false
        return try {
            val relative = file.parentFile?.relativeTo(root)?.path.orEmpty()
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, file.name)
                put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
                put(MediaStore.Video.Media.RELATIVE_PATH, if (relative.isEmpty()) "Movies/VYBE" else "Movies/VYBE/$relative")
            }
            val uri = contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return false
            contentResolver.openOutputStream(uri)?.use { out -> file.inputStream().use { it.copyTo(out) } }
            file.delete()
            true
        } catch (_: Exception) {
            false
        }
    }

    private fun startAsForeground() {
        val manager = getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        }
        val notification: Notification = NotificationCompat.Builder(this, CHANNEL)
            .setContentTitle("VYBE Player")
            .setContentText("Baixando...")
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= 29) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    companion object {
        const val ACTION_CANCEL = "com.vybe.player.CANCEL"
        const val EXTRA_URL = "url"
        const val EXTRA_WHOLE = "whole"
        const val EXTRA_SUBFOLDER = "subfolder"
        const val EXTRA_FORMAT = "format"
        const val EXTRA_QUALITY = "quality"
        const val PROCESS_ID = "vybe-download"
        private const val CHANNEL = "downloads"
        private const val NOTIFICATION_ID = 7
    }
}
