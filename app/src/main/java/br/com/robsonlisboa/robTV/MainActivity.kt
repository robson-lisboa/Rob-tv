package br.com.robsonlisboa.robTV

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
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
        private const val KEY_FAVORITES = "favorite_channels"
        private const val BG = 0xFF080D18.toInt()
        private const val PANEL = 0xFF111B2B.toInt()
        private const val PANEL_LIGHT = 0xFF18253A.toInt()
        private const val ACCENT = 0xFF3985FF.toInt()
        private const val MUTED = 0xFF91A1B8.toInt()
        private const val GREEN = 0xFF36D399.toInt()
    }

    private var player: ExoPlayer? = null
    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val mainHandler = Handler(Looper.getMainLooper())
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var channelList: LinearLayout
    private lateinit var categoryList: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var nowPlayingText: TextView
    private lateinit var countText: TextView
    private var allChannels: List<Channel> = emptyList()
    private var currentCategory = "Todos"
    private var currentChannel: Channel? = null
    private var retryCount = 0
    private val favoriteUrls = mutableSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        favoriteUrls.addAll(getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_FAVORITES, emptySet()) ?: emptySet())
        buildHomeScreen()
        val savedUrl = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PLAYLIST, null)
        if (!savedUrl.isNullOrBlank()) loadPlaylist(savedUrl)
        else statusText.text = "Adicione sua lista M3U nas configurações para começar."
    }

    private fun buildHomeScreen() {
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        val toolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(18), dp(14))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("RobTV", 28f, Color.WHITE, true))
        brand.addView(label("ENTRETENIMENTO AO VIVO", 9f, MUTED, true))
        toolbar.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        toolbar.addView(actionText("⚙", "Configurações") { showPlaylistSettings() })
        page.addView(toolbar)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(16), 0, dp(16), dp(26))
        }
        val content = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }

        val playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(PANEL, 20)
            setPadding(dp(8), dp(8), dp(8), dp(12))
        }
        playerView = PlayerView(this).apply {
            useController = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
            controllerShowTimeoutMs = 3500
        }
        playerCard.addView(playerView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(220)))
        val nowPlayingRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(10), dp(12), dp(10), 0)
        }
        nowPlayingRow.addView(View(this).apply {
            background = rounded(GREEN, 20)
        }, LinearLayout.LayoutParams(dp(7), dp(7)))
        nowPlayingText = label("  Nenhum canal selecionado", 12f, MUTED, true)
        nowPlayingRow.addView(nowPlayingText, LinearLayout.LayoutParams(0,
            ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        nowPlayingRow.addView(label("AO VIVO", 9f, GREEN, true).apply {
            background = rounded(0x2236D399, 30)
            setPadding(dp(9), dp(5), dp(9), dp(5))
        })
        playerCard.addView(nowPlayingRow)
        content.addView(playerCard, matchWidth())

        statusText = label("Pronto para conectar.", 12f, MUTED).apply {
            setPadding(dp(4), dp(13), dp(4), dp(10))
        }
        content.addView(statusText)

        val titleRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(8))
        }
        titleRow.addView(label("Canais", 22f, Color.WHITE, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        countText = label("0 CANAIS", 10f, MUTED, true)
        titleRow.addView(countText)
        content.addView(titleRow)

        searchInput = EditText(this).apply {
            hint = "Buscar canal ou categoria"
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = rounded(PANEL, 14)
            setPadding(dp(15), dp(5), dp(15), dp(5))
            addTextChangedListener(SimpleTextWatcher { renderChannels() })
        }
        content.addView(searchInput, matchWidth().apply {
            topMargin = dp(4); bottomMargin = dp(12)
        })

        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        categoryList = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        categoryScroll.addView(categoryList)
        content.addView(categoryScroll, matchWidth().apply { bottomMargin = dp(12) })

        channelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        content.addView(channelList, matchWidth())
        scroll.addView(content)
        page.addView(scroll, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(page)
    }

    private fun showPlaylistSettings() {
        val input = EditText(this).apply {
            hint = "https://servidor.com/lista.m3u"
            setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PLAYLIST, ""))
            setSingleLine(true)
            textSize = 14f
            setTextColor(Color.WHITE)
            setHintTextColor(MUTED)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(PANEL_LIGHT, 12)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(label("Sua lista fica salva no aparelho e não aparece na tela principal.", 13f, MUTED))
            addView(input, matchWidth().apply { topMargin = dp(14) })
        }
        AlertDialog.Builder(this)
            .setTitle("Fonte de canais")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Remover lista") { _, _ ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_PLAYLIST).apply()
                allChannels = emptyList()
                currentCategory = "Todos"
                releasePlayer()
                nowPlayingText.text = "  Nenhum canal selecionado"
                updateCatalog()
                statusText.text = "Lista removida."
            }
            .setPositiveButton("Salvar e conectar") { _, _ ->
                val address = input.text.toString().trim()
                if (!address.startsWith("https://", true)) {
                    statusText.text = "Use um endereço HTTPS válido."
                } else {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit()
                        .putString(KEY_PLAYLIST, address).apply()
                    loadPlaylist(address)
                }
            }
            .show()
    }

    private fun loadPlaylist(playlistUrl: String) {
        runOnUiThread {
            statusText.text = "Conectando à fonte de canais..."
            channelList.removeAllViews()
        }
        networkExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(playlistUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 30000
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 RobTV/1.0")
                connection.setRequestProperty("Accept", "application/x-mpegURL, audio/x-mpegurl, */*")
                connection.setRequestProperty("Accept-Encoding", "identity")
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("HTTP " + code + " ao baixar a lista")
                val text = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    .removePrefix("\uFEFF")
                val channels = M3uParser.parse(text)
                runOnUiThread {
                    allChannels = channels
                    currentCategory = "Todos"
                    updateCatalog()
                    statusText.text = if (channels.isEmpty())
                        "A fonte respondeu, mas não contém canais M3U reconhecidos."
                    else "Lista carregada. Toque em um canal para assistir."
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

    private fun updateCatalog() {
        renderCategories()
        renderChannels()
        if (::countText.isInitialized) countText.text = allChannels.size.toString() + " CANAIS"
    }

    private fun renderCategories() {
        if (!::categoryList.isInitialized) return
        categoryList.removeAllViews()
        val groups = allChannels.mapNotNull { it.group?.trim()?.takeIf { group -> group.isNotEmpty() } }
            .distinct().sorted()
        val categories = listOf("Todos", "Favoritos") + groups
        categories.forEach { category ->
            val selected = currentCategory.equals(category, true)
            val chip = label(category, 12f, if (selected) Color.WHITE else MUTED, selected).apply {
                background = rounded(if (selected) ACCENT else PANEL, 30)
                setPadding(dp(15), dp(9), dp(15), dp(9))
                setOnClickListener {
                    currentCategory = category
                    renderCategories()
                    renderChannels()
                }
            }
            categoryList.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { marginEnd = dp(8) })
        }
    }

    private fun renderChannels() {
        if (!::channelList.isInitialized) return
        channelList.removeAllViews()
        val query = if (::searchInput.isInitialized) searchInput.text.toString().trim() else ""
        val filtered = allChannels.filter { channel ->
            val categoryMatch = when (currentCategory) {
                "Todos" -> true
                "Favoritos" -> favoriteUrls.contains(channel.streamUrl)
                else -> channel.group.equals(currentCategory, true)
            }
            categoryMatch && (channel.name.contains(query, true) ||
                (channel.group?.contains(query, true) == true))
        }
        if (filtered.isEmpty()) {
            channelList.addView(label(
                if (allChannels.isEmpty()) "Sua programação aparecerá aqui quando conectar uma lista."
                else if (currentCategory == "Favoritos") "Você ainda não salvou favoritos."
                else "Nenhum canal encontrado.", 13f, MUTED
            ).apply {
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(28))
                background = rounded(PANEL, 14)
            })
            return
        }
        filtered.forEachIndexed { index, channel ->
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(PANEL, 15)
                setPadding(dp(13), dp(12), dp(12), dp(12))
                isClickable = true
                isFocusable = true
                setOnClickListener { playChannel(channel) }
            }
            row.addView(label(channel.name.take(1).uppercase(), 17f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = rounded(PANEL_LIGHT, 11)
                setPadding(dp(12), dp(10), dp(12), dp(10))
                minWidth = dp(42)
            })
            val details = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(12), 0, dp(5), 0)
            }
            details.addView(label(channel.name, 14f, Color.WHITE, true))
            details.addView(label(channel.group?.takeIf { it.isNotBlank() } ?: "TV ao vivo", 11f, MUTED))
            row.addView(details, LinearLayout.LayoutParams(0,
                ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            val favorite = actionText(if (favoriteUrls.contains(channel.streamUrl)) "★" else "☆",
                "Adicionar ou remover favorito") {
                toggleFavorite(channel)
            }
            favorite.setTextColor(if (favoriteUrls.contains(channel.streamUrl)) 0xFFFFC857.toInt() else MUTED)
            row.addView(favorite)
            row.addView(label("›", 25f, ACCENT, true).apply {
                setPadding(dp(8), 0, dp(3), 0)
            })
            channelList.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) })
        }
        countText.text = filtered.size.toString() + " EXIBIDOS"
    }

    private fun toggleFavorite(channel: Channel) {
        if (!favoriteUrls.add(channel.streamUrl)) favoriteUrls.remove(channel.streamUrl)
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putStringSet(KEY_FAVORITES, favoriteUrls.toSet()).apply()
        renderCategories()
        renderChannels()
    }

    private fun playChannel(channel: Channel) {
        releasePlayer()
        currentChannel = channel
        retryCount = 0
        nowPlayingText.text = "  " + channel.name
        statusText.text = "Conectando ao sinal de " + channel.name + "..."
        startPlayback(channel)
    }

    private fun startPlayback(channel: Channel) {
        try {
            val httpFactory = DefaultHttpDataSource.Factory()
                .setUserAgent("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36 RobTV/1.0")
                .setConnectTimeoutMs(15000)
                .setReadTimeoutMs(30000)
                .setAllowCrossProtocolRedirects(true)
                .setDefaultRequestProperties(mapOf(
                    "Accept" to "*/*",
                    "Connection" to "keep-alive"
                ))
            val mediaSourceFactory = DefaultMediaSourceFactory(this)
                .setDataSourceFactory(httpFactory)
            player = ExoPlayer.Builder(this)
                .setMediaSourceFactory(mediaSourceFactory)
                .build().also { exoPlayer ->
                    playerView.player = exoPlayer
                    exoPlayer.addListener(object : Player.Listener {
                        override fun onPlaybackStateChanged(state: Int) {
                            when (state) {
                                Player.STATE_BUFFERING -> statusText.text = "Carregando transmissão ao vivo..."
                                Player.STATE_READY -> {
                                    retryCount = 0
                                    statusText.text = "Ao vivo: " + channel.name
                                }
                                Player.STATE_ENDED -> statusText.text = "A transmissão foi encerrada pela fonte."
                            }
                        }

                        override fun onPlayerError(error: PlaybackException) {
                            val httpCode = findHttpStatus(error)
                            val detail = if (httpCode != null) "HTTP " + httpCode
                                else error.errorCodeName
                            if (retryCount < 2 && (error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ||
                                    error.errorCode == PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ||
                                    error.errorCode == PlaybackException.ERROR_CODE_IO_UNSPECIFIED)) {
                                retryCount++
                                statusText.text = "Conexão interrompida. Tentando novamente (" + retryCount + "/2)..."
                                mainHandler.postDelayed({
                                    if (player != null && currentChannel?.streamUrl == channel.streamUrl) {
                                        exoPlayer.prepare()
                                        exoPlayer.play()
                                    }
                                }, 1800)
                            } else {
                                statusText.text = "Não foi possível reproduzir: " + detail +
                                    ". A fonte pode bloquear o acesso ou estar indisponível."
                            }
                        }
                    })
                    exoPlayer.setMediaItem(MediaItem.fromUri(channel.streamUrl))
                    exoPlayer.prepare()
                    exoPlayer.playWhenReady = true
                }
        } catch (error: Exception) {
            statusText.text = "Falha ao iniciar o canal: " + (error.message ?: "erro desconhecido")
        }
    }

    private fun findHttpStatus(error: PlaybackException): Int? {
        var cause: Throwable? = error
        while (cause != null) {
            if (cause is androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException) {
                return cause.responseCode
            }
            cause = cause.cause
        }
        return null
    }

    private fun actionText(text: String, description: String, action: () -> Unit) =
        label(text, 22f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            contentDescription = description
            background = rounded(PANEL, 13)
            setPadding(dp(13), dp(8), dp(13), dp(8))
            isClickable = true
            isFocusable = true
            setOnClickListener { action() }
        }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    private fun releasePlayer() {
        mainHandler.removeCallbacksAndMessages(null)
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
        mainHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    private class SimpleTextWatcher(private val changed: () -> Unit) : android.text.TextWatcher {
        override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
        override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = changed()
        override fun afterTextChanged(s: android.text.Editable?) = Unit
    }
}
