package br.com.robsonlisboa.robTV

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import br.com.robsonlisboa.robTV.data.M3uParser
import br.com.robsonlisboa.robTV.model.Channel
import java.net.HttpURLConnection
import java.net.URL
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        private const val PREFS = "robtv_preferences"
        private const val KEY_PLAYLIST = "playlist_url"
        private const val BG = 0xFF080D18.toInt()
        private const val PANEL = 0xFF111B2B.toInt()
        private const val ACCENT = 0xFF2878F0.toInt()
        private const val MUTED = 0xFF91A1B8.toInt()
    }

    private var player: ExoPlayer? = null
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var channelList: LinearLayout
    private lateinit var searchInput: EditText
    private var allChannels: List<Channel> = emptyList()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        buildHomeScreen()
        val savedUrl = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PLAYLIST, null)
        if (!savedUrl.isNullOrBlank()) loadPlaylist(savedUrl)
        else statusText.text = "Adicione sua lista nas configurações para começar."
    }

    private fun buildHomeScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(16), dp(14))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("RobTV", 27f, Color.WHITE, true))
        brand.addView(label("SUA TV. DO SEU JEITO.", 10f, MUTED, true))
        toolbar.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(label("⚙", 25f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(PANEL, 14)
            setPadding(dp(14), dp(8), dp(14), dp(8))
            contentDescription = "Configurações da lista"
            setOnClickListener { showPlaylistSettings() }
        })
        page.addView(toolbar)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(16), 0, dp(16), dp(24))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(PANEL, 18)
            setPadding(dp(8), dp(8), dp(8), dp(10))
        }
        playerView = PlayerView(this).apply {
            useController = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
        }
        playerCard.addView(playerView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(210)))
        playerCard.addView(label("  PRONTO PARA ASSISTIR", 11f, MUTED, true).apply {
            setPadding(dp(8), dp(12), dp(8), dp(2))
        })
        content.addView(playerCard, matchWidth())

        statusText = label("Carregando...", 12f, MUTED).apply {
            setPadding(dp(4), dp(12), dp(4), dp(12))
        }
        content.addView(statusText)

        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        header.addView(label("Canais", 21f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        header.addView(label("AO VIVO", 10f, 0xFF65D6A3.toInt(), true).apply {
            background = rounded(0x2229C785, 30)
            setPadding(dp(10), dp(5), dp(10), dp(5))
        })
        content.addView(header, matchWidth())

        searchInput = EditText(this).apply {
            hint = "Buscar canal..."
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = rounded(PANEL, 14)
            setPadding(dp(14), dp(4), dp(14), dp(4))
            addTextChangedListener(SimpleTextWatcher { renderChannels() })
        }
        content.addView(searchInput, matchWidth().apply {
            topMargin = dp(12); bottomMargin = dp(12)
        })
        channelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(channelList, matchWidth())
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    private fun showPlaylistSettings() {
        val input = EditText(this).apply {
            hint = "https://endereco-da-lista/lista.m3u"
            setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PLAYLIST, ""))
            setSingleLine(true)
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(14), dp(12), dp(14), dp(12))
            selectAllOnFocus = true
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(label("Cole o endereço da playlist M3U. Ele ficará salvo aqui e não aparecerá na tela principal.", 13f, MUTED))
            addView(input, matchWidth().apply { topMargin = dp(14) })
        }
        AlertDialog.Builder(this)
            .setTitle("Configurar lista")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Remover lista") { _, _ ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_PLAYLIST).apply()
                allChannels = emptyList()
                renderChannels()
                statusText.text = "Lista removida. Adicione outra nas configurações."
                releasePlayer()
            }
            .setPositiveButton("Salvar e carregar") { _, _ ->
                val url = input.text.toString().trim()
                if (!url.startsWith("https://", true)) {
                    statusText.text = "Informe um endereço HTTPS válido."
                } else {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_PLAYLIST, url).apply()
                    loadPlaylist(url)
                }
            }
            .show()
    }

    private fun loadPlaylist(playlistUrl: String) {
        runOnUiThread {
            statusText.text = "Conectando à sua lista..."
            channelList.removeAllViews()
        }
        networkExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(playlistUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "RobTV/1.0")
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("Servidor respondeu HTTP " + code)
                val content = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val channels = M3uParser.parse(content)
                runOnUiThread {
                    allChannels = channels
                    renderChannels()
                    statusText.text = if (channels.isEmpty())
                        "A lista abriu, mas nenhum canal foi reconhecido."
                    else channels.size.toString() + " canais disponíveis. Escolha um para assistir."
                }
            } catch (error: Exception) {
                runOnUiThread {
                    statusText.text = "Não foi possível carregar a lista: " +
                        (error.message ?: "verifique a conexão")
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun renderChannels() {
        if (!::channelList.isInitialized) return
        channelList.removeAllViews()
        val query = if (::searchInput.isInitialized) searchInput.text.toString().trim() else ""
        val filtered = allChannels.filter {
            it.name.contains(query, true) || (it.group?.contains(query, true) == true)
        }
        if (filtered.isEmpty()) {
            channelList.addView(label(
                if (allChannels.isEmpty()) "Sua lista ainda não tem canais carregados."
                else "Nenhum canal encontrado.", 13f, MUTED
            ).apply { setPadding(dp(8), dp(22), dp(8), dp(22)) })
            return
        }
        filtered.forEachIndexed { index, channel ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(PANEL, 14)
                setPadding(dp(14), dp(13), dp(14), dp(13))
                isClickable = true
                isFocusable = true
                setOnClickListener { playChannel(channel) }
            }
            row.addView(label("%02d".format(index + 1), 12f, ACCENT, true).apply {
                gravity = Gravity.CENTER
                background = rounded(0x222878F0, 9)
                setPadding(dp(9), dp(8), dp(9), dp(8))
            })
            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(8), 0)
            }
            details.addView(label(channel.name, 15f, Color.WHITE, true))
            details.addView(label(channel.group?.takeIf { it.isNotBlank() } ?: "TV ao vivo", 11f, MUTED))
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            row.addView(label("▶", 15f, ACCENT, true))
            channelList.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
    }

    private fun playChannel(channel: Channel) {
        releasePlayer()
        statusText.text = "Abrindo " + channel.name + "..."
        try {
            player = ExoPlayer.Builder(this).build().also { exoPlayer ->
                playerView.player = exoPlayer
                exoPlayer.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_READY)
                            statusText.text = "Assistindo: " + channel.name
                    }
                    override fun onPlayerError(error: PlaybackException) {
                        statusText.text = "Falha em " + channel.name + ": " + error.errorCodeName
                    }
                })
                exoPlayer.setMediaItem(MediaItem.fromUri(channel.streamUrl))
                exoPlayer.prepare()
                exoPlayer.playWhenReady = true
            }
        } catch (error: Exception) {
            releasePlayer()
            statusText.text = "Falha ao iniciar o canal: " + (error.message ?: "erro desconhecido")
        }
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun releasePlayer() {
        if (::playerView.isInitialized) playerView.player = null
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

    private class SimpleTextWatcher(private val changed: () -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = changed()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }
}
