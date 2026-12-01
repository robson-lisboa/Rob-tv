package br.com.robsonlisboa.robTV

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.Uri
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.atomic.AtomicBoolean

class HlsRecordingService : Service() {
    companion object {
        const val ACTION_START = "br.com.robsonlisboa.robTV.action.START_RECORDING"
        const val ACTION_STOP = "br.com.robsonlisboa.robTV.action.STOP_RECORDING"
        const val ACTION_STATE = "br.com.robsonlisboa.robTV.action.RECORDING_STATE"
        const val EXTRA_RECORDING = "recording_active"
        const val EXTRA_MESSAGE = "recording_message"
        const val EXTRA_URL = "stream_url"
        const val EXTRA_OUTPUT = "output_uri"
        const val EXTRA_CHANNEL = "channel_name"
        private const val CHANNEL_ID = "rosa_tv_recording"
        private const val NOTIFICATION_ID = 4107
    }

    private val stopping = AtomicBoolean(false)
    @Volatile private var worker: Thread? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopping.set(true)
            worker?.interrupt()
            if (worker == null) stopSelf(startId)
            return START_NOT_STICKY
        }
        if (intent?.action != ACTION_START || worker?.isAlive == true) return START_NOT_STICKY

        val streamUrl = intent.getStringExtra(EXTRA_URL) ?: return START_NOT_STICKY
        val outputText = intent.getStringExtra(EXTRA_OUTPUT) ?: return START_NOT_STICKY
        val channelName = intent.getStringExtra(EXTRA_CHANNEL) ?: "Canal"
        val outputUri = Uri.parse(outputText)

        createNotificationChannel()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, buildNotification(channelName), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } else {
            startForeground(NOTIFICATION_ID, buildNotification(channelName))
        }
        stopping.set(false)
        sendRecordingState(true, "Iniciando gravação: $channelName")
        worker = Thread {
            var finalMessage = "Gravação finalizada."
            try {
                contentResolver.openOutputStream(outputUri, "w")?.buffered()?.use { output ->
                    if (output == null) throw IllegalStateException("Não foi possível abrir o arquivo.")
                    recordLiveHls(streamUrl, output)
                } ?: throw IllegalStateException("Destino de gravação indisponível.")
            } catch (_: InterruptedException) {
                finalMessage = "Gravação parada."
            } catch (error: Exception) {
                finalMessage = "Falha na gravação: ${error.message ?: "transmissão incompatível"}"
                android.util.Log.e("RosaTVRecorder", finalMessage, error)
                updateNotification(finalMessage)
            } finally {
                if (stopping.get()) finalMessage = "Gravação parada."
                sendRecordingState(false, finalMessage)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } else {
                    @Suppress("DEPRECATION")
                    stopForeground(true)
                }
                stopSelf()
            }
        }.apply { name = "RosaTV-HLS-Recorder"; start() }
        return START_NOT_STICKY
    }

    private fun recordLiveHls(initialUrl: String, output: java.io.OutputStream) {
        var playlistUrl = initialUrl
        var playlist = fetchText(playlistUrl)
        if (playlist.trimStart().startsWith("#EXTM3U").not()) {
            throw IllegalArgumentException("A fonte não retornou uma playlist HLS.")
        }
        if (playlist.contains("#EXT-X-STREAM-INF")) {
            val base = URL(playlistUrl)
            val lines = playlist.lineSequence().map { it.trim() }.toList()
            val variants = lines.mapIndexedNotNull { index, line ->
                if (!line.startsWith("#EXT-X-STREAM-INF:")) return@mapIndexedNotNull null
                val bandwidth = Regex("""(?:^|,)\\s*BANDWIDTH=(\\d+)""")
                    .find(line.substringAfter(":"))?.groupValues?.getOrNull(1)?.toLongOrNull() ?: 0L
                val uri = lines.drop(index + 1).firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                if (uri == null) null else bandwidth to uri
            }
            val variant = variants.maxByOrNull { it.first }?.second
                ?: throw IllegalArgumentException("Playlist master sem variante de vídeo.")
            playlistUrl = URL(base, variant).toString()
        }

        val seenSegments = linkedSetOf<String>()
        var targetDurationMs = 6000L
        while (!stopping.get() && !Thread.currentThread().isInterrupted) {
            playlist = fetchText(playlistUrl)
            if (playlist.contains("#EXT-X-KEY") &&
                playlist.lineSequence().any { it.trim().startsWith("#EXT-X-KEY") && !it.contains("METHOD=NONE") }) {
                throw IllegalArgumentException("HLS criptografado não é suportado nesta versão.")
            }
            if (playlist.contains("#EXT-X-MAP")) {
                throw IllegalArgumentException("HLS fMP4 não é suportado nesta versão; use segmentos MPEG-TS.")
            }
            if (playlist.contains("#EXT-X-BYTERANGE")) {
                throw IllegalArgumentException("HLS com segmentos por intervalo de bytes não é suportado nesta versão.")
            }
            val lines = playlist.lines().map { it.trim() }
            val target = lines.firstOrNull { it.startsWith("#EXT-X-TARGETDURATION:") }
                ?.substringAfter(":")?.toDoubleOrNull()
            if (target != null) targetDurationMs = (target * 1000).toLong().coerceAtLeast(2000L)
            var expectSegment = false
            var downloaded = false
            for (line in lines) {
                if (stopping.get() || Thread.currentThread().isInterrupted) break
                if (line.startsWith("#EXTINF:")) {
                    expectSegment = true
                } else if (expectSegment && line.isNotEmpty() && !line.startsWith("#")) {
                    expectSegment = false
                    val segmentUrl = URL(URL(playlistUrl), line).toString()
                    if (seenSegments.add(segmentUrl)) {
                        val bytes = fetchBytes(segmentUrl)
                        if (bytes.isEmpty()) throw IllegalArgumentException("A fonte enviou um segmento vazio.")
                        if (bytes[0] != 0x47.toByte() || bytes.size % 188 != 0) {
                            throw IllegalArgumentException("O segmento não está no formato MPEG-TS esperado.")
                        }
                        output.write(bytes)
                        output.flush()
                        downloaded = true
                    }
                }
            }
            if (lines.any { it == "#EXT-X-ENDLIST" }) break
            if (!downloaded) Thread.sleep((targetDurationMs / 2).coerceIn(2000L, 10000L))
        }
    }

    private fun fetchText(address: String): String {
        val connection = openConnection(address)
        return try {
            BufferedReader(InputStreamReader(connection.inputStream, Charsets.UTF_8)).use { it.readText() }
        } finally { connection.disconnect() }
    }

    private fun fetchBytes(address: String): ByteArray {
        val connection = openConnection(address)
        return try { connection.inputStream.use { it.readBytes() } }
        finally { connection.disconnect() }
    }

    private fun openConnection(address: String): HttpURLConnection {
        val connection = URL(address).openConnection() as HttpURLConnection
        connection.connectTimeout = 15000
        connection.readTimeout = 30000
        connection.setRequestProperty("User-Agent", "RosaTV/1.0 (Android)")
        connection.instanceFollowRedirects = true
        val code = connection.responseCode
        if (code !in 200..299) {
            connection.disconnect()
            throw IllegalStateException("HTTP $code ao acessar a transmissão.")
        }
        return connection
    }

    private fun sendRecordingState(active: Boolean, message: String) {
        getSharedPreferences("robtv_preferences", MODE_PRIVATE).edit()
            .putBoolean("recording_active", active).apply()
        sendBroadcast(Intent(ACTION_STATE).setPackage(packageName).apply {
            putExtra(EXTRA_RECORDING, active)
            putExtra(EXTRA_MESSAGE, message)
        })
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(CHANNEL_ID, "Gravação ROSA TV", NotificationManager.IMPORTANCE_LOW)
            getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        }
    }

    private fun buildNotification(name: String): Notification {
        val stopIntent = PendingIntent.getService(
            this, 4108, Intent(this, HlsRecordingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("ROSA TV • Gravando")
            .setContentText(name)
            .setOngoing(true)
            .addAction(android.R.drawable.ic_media_pause, "Parar", stopIntent)
            .build()
    }

    private fun updateNotification(message: String) {
        val notification = NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.presence_video_online)
            .setContentTitle("ROSA TV • Gravação")
            .setContentText(message)
            .setAutoCancel(true)
            .build()
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID + 1, notification)
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopping.set(true)
        worker?.interrupt()
        stopSelf(startId)
    }

    override fun onDestroy() {
        stopping.set(true)
        worker?.interrupt()
        super.onDestroy()
    }
}
