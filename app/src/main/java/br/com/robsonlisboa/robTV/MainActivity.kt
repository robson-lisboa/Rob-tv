package br.com.robsonlisboa.robTV

import android.app.Activity
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import br.com.robsonlisboa.robTV.data.M3uParser
import br.com.robsonlisboa.robTV.model.Channel
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {

    private var player: ExoPlayer? = null
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var playlistInput: EditText
    private lateinit var channelList: LinearLayout

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(32, 20, 32, 20)
            setBackgroundColor(0xFF101827.toInt())
        }

        val title = TextView(this).apply {
            text = "RobTV"
            textSize = 30f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
        }
        root.addView(title, matchWidth())

        val subtitle = TextView(this).apply {
            text = "TV pela internet • use uma playlist autorizada"
            textSize = 16f
            setTextColor(0xFFB8C4D6.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 4, 0, 12)
        }
        root.addView(subtitle, matchWidth())

        playerView = PlayerView(this).apply {
            useController = true
            setBackgroundColor(0xFF000000.toInt())
        }
        root.addView(
            playerView,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                1.2f
            )
        )

        playlistInput = EditText(this).apply {
            hint = "https://exemplo.com/lista.m3u"
            textSize = 16f
            isSingleLine = true
            setTextColor(0xFFFFFFFF.toInt())
            setHintTextColor(0xFF9AA8BA.toInt())
            setSelectAllOnFocus(true)
            isFocusable = true
        }
        root.addView(playlistInput, matchWidth())

        val loadButton = Button(this).apply {
            text = "Carregar lista M3U"
            setOnClickListener { loadPlaylist() }
        }
        root.addView(loadButton)

        statusText = TextView(this).apply {
            text = "Informe o endereço HTTPS de uma playlist M3U autorizada."
            textSize = 14f
            setTextColor(0xFFFFFFFF.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 8, 0, 8)
        }
        root.addView(statusText, matchWidth())

        val listTitle = TextView(this).apply {
            text = "CANAIS"
            textSize = 18f
            setTextColor(0xFFFFFFFF.toInt())
            setPadding(0, 8, 0, 6)
        }
        root.addView(listTitle, matchWidth())

        val channelScroll = ScrollView(this)
        channelList = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
        }
        channelScroll.addView(channelList)
        root.addView(
            channelScroll,
            LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                0,
                0.8f
            )
        )

        setContentView(root)
        playlistInput.requestFocus()
    }

    private fun loadPlaylist() {
        val playlistUrl = playlistInput.text.toString().trim()
        if (!playlistUrl.startsWith("https://", ignoreCase = true)) {
            statusText.text = "Use um endereço HTTPS válido para a playlist."
            return
        }

        statusText.text = "Carregando playlist..."
        channelList.removeAllViews()

        networkExecutor.execute {
            try {
                val connection = URL(playlistUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.requestMethod = "GET"
                connection.setRequestProperty("User-Agent", "RobTV/0.1")
                val content = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                connection.disconnect()

                val channels = M3uParser.parse(content)
                runOnUiThread {
                    showChannels(channels)
                    statusText.text = if (channels.isEmpty()) {
                        "Nenhum canal válido encontrado. Confira o formato da lista."
                    } else {
                        "${channels.size} canal(is) carregado(s). Selecione para assistir."
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "Não foi possível carregar a lista. Confira o endereço e a conexão."
                }
            }
        }
    }

    private fun showChannels(channels: List<Channel>) {
        channelList.removeAllViews()
        channels.forEach { channel ->
            val channelButton = Button(this).apply {
                text = channel.group?.let { "${channel.name}  •  $it" } ?: channel.name
                contentDescription = "Reproduzir ${channel.name}"
                setOnClickListener {
                    playChannel(channel)
                }
            }
            channelList.addView(
                channelButton,
                LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT,
                    ViewGroup.LayoutParams.WRAP_CONTENT
                )
            )
        }
    }

    private fun playChannel(channel: Channel) {
        releasePlayer()
        statusText.text = "Preparando reprodução: ${channel.name}"

        try {
            player = ExoPlayer.Builder(this).build().also { exoPlayer ->
                playerView.player = exoPlayer

                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY) {
                            statusText.text = "Reproduzindo: ${channel.name}"
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        runOnUiThread {
                            statusText.text = "Falha ao reproduzir ${channel.name}. Código: ${error.errorCodeName}. Detalhe: ${error.message ?: "não informado"}"
                        }
                    }
                })

                exoPlayer.setMediaItem(MediaItem.fromUri(channel.streamUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
        } catch (error: Exception) {
            releasePlayer()
            statusText.text = "Não foi possível iniciar o player: ${error.message ?: "erro desconhecido"}"
        }
    }

    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun releasePlayer() {
        if (::playerView.isInitialized) {
            playerView.player = null
        }
        player?.release()
        player = null
    }

    override fun onStop() {
        releasePlayer()
        super.onStop()
    }

    override fun onDestroy() {
        networkExecutor.shutdownNow()
        super.onDestroy()
    }
}
