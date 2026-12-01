package br.com.robsonlisboa.robTV

import android.app.Activity
import android.app.AlertDialog
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import br.com.robsonlisboa.robTV.data.M3uParser
import br.com.robsonlisboa.robTV.model.Channel
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        private const val PREFS = "robtv_preferences"
        private const val KEY_PLAYLIST = "playlist_url"
        private const val KEY_FAVORITES = "favorite_streams"
        private const val BG = 0xFF080D18.toInt()
        private const val SURFACE = 0xFF111B2B.toInt()
        private const val SURFACE_2 = 0xFF172338.toInt()
        private const val ACCENT = 0xFF397BFF.toInt()
        private const val TEXT = 0xFFF4F7FC.toInt()
        private const val MUTED = 0xFF91A1B8.toInt()
        private const val GREEN = 0xFF35C995.toInt()
    }

    private val networkExecutor = Executors.newSingleThreadExecutor()
    private var player: ExoPlayer? = null
    private lateinit var playerView: PlayerView
    private lateinit var statusText: TextView
    private lateinit var nowPlayingTitle: TextView
    private lateinit var nowPlayingSubtitle: TextView
    private lateinit var channelList: LinearLayout
    private lateinit var categoryList: LinearLayout
    private lateinit var searchInput: EditText
    private lateinit var retryButton: TextView
    private var allChannels: List<Channel> = emptyList()
    private var selectedCategory = "Todos"
    private var currentChannel: Channel? = null
    private var favorites = mutableSetOf<String>()
    private lateinit var mainPage: LinearLayout
    private lateinit var mainToolbar: LinearLayout
    private lateinit var mainScroll: ScrollView
    private lateinit var mainContent: LinearLayout
    private lateinit var playerCard: LinearLayout
    private lateinit var playerHeader: LinearLayout
    private lateinit var playerActions: LinearLayout
    private lateinit var fullscreenButton: TextView
    private var isFullscreen = false
    private var typedChannelNumber = ""
    private val keyHandler = Handler(Looper.getMainLooper())
    private val channelNumberRunnable = Runnable { tuneTypedChannel() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        favorites = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_FAVORITES, emptySet())?.toMutableSet() ?: mutableSetOf()
        buildHomeScreen()
        initializePlayer()
        val savedUrl = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PLAYLIST, null)
        if (!savedUrl.isNullOrBlank()) loadPlaylist(savedUrl)
        else showStatus("Sua TV começa aqui. Adicione uma lista nas configurações.")
    }

    private fun buildHomeScreen() {
        // Premium OTT layout: fixed navigation rail + spacious content canvas.
        mainPage = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(BG)
        }

        mainToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            setPadding(dp(10), dp(24), dp(10), dp(18))
            background = rounded(0xFF0B1220.toInt(), 0)
        }
        val brandMark = label("R", 27f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
            background = rounded(ACCENT, 17)
            layoutParams = LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(8) }
        }
        mainToolbar.addView(brandMark)
        mainToolbar.addView(label("ROBTV", 10f, TEXT, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, dp(28))
        })
        fun railItem(symbol: String, caption: String, selected: Boolean = false, action: () -> Unit) {
            val item = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                isFocusable = true
                isClickable = true
                background = rounded(if (selected) 0xFF1B3765.toInt() else Color.TRANSPARENT, 14)
                setPadding(dp(7), dp(11), dp(7), dp(10))
                setOnClickListener { action() }
                setOnFocusChangeListener { v, focus ->
                    v.background = rounded(if (focus || selected) 0xFF1B3765.toInt() else Color.TRANSPARENT, 14)
                }
            }
            item.addView(label(symbol, 21f, if (selected) 0xFF78A8FF.toInt() else MUTED, true).apply { gravity = Gravity.CENTER })
            item.addView(label(caption, 9f, if (selected) TEXT else MUTED, true).apply { gravity = Gravity.CENTER; setPadding(0, dp(4), 0, 0) })
            mainToolbar.addView(item, LinearLayout.LayoutParams(dp(58), dp(62)).apply { bottomMargin = dp(7) })
        }
        railItem("⌂", "INÍCIO", true) { mainScroll.smoothScrollTo(0, 0) }
        railItem("▤", "AO VIVO") { mainScroll.smoothScrollTo(0, dp(390)) }
        railItem("★", "FAVORITOS") {
            selectedCategory = "Favoritos"
            renderCategories()
            renderChannels()
            mainScroll.smoothScrollTo(0, dp(390))
        }
        val railSpacer = View(this)
        mainToolbar.addView(railSpacer, LinearLayout.LayoutParams(1, 0, 1f))
        railItem("⚙", "AJUSTES") { showPlaylistSettings() }
        mainPage.addView(mainToolbar, LinearLayout.LayoutParams(dp(78), ViewGroup.LayoutParams.MATCH_PARENT))

        mainScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(26), dp(18), dp(26), dp(28))
            overScrollMode = View.OVER_SCROLL_NEVER
        }
        mainContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val topLine = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(18))
        }
        val greeting = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        greeting.addView(label("SUA CENTRAL DE ENTRETENIMENTO", 10f, 0xFF78A8FF.toInt(), true))
        greeting.addView(label("Assista ao que você gosta.", 23f, TEXT, true).apply { setPadding(0, dp(4), 0, 0) })
        topLine.addView(greeting, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        topLine.addView(label("●  AO VIVO", 10f, GREEN, true).apply {
            background = rounded(0xFF12352F.toInt(), 30)
            setPadding(dp(12), dp(8), dp(12), dp(8))
        })
        mainContent.addView(topLine)

        playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF121F33.toInt(), 22)
            setPadding(dp(12), dp(12), dp(12), dp(14))
        }
        playerHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(3), dp(7), dp(10))
        }
        val liveLabel = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        liveLabel.addView(label("●", 10f, GREEN, true))
        liveLabel.addView(label("  TRANSMISSÃO EM DESTAQUE", 10f, MUTED, true))
        playerHeader.addView(liveLabel, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        playerHeader.addView(label("ROBTV PREMIUM", 9f, 0xFF7890B3.toInt(), true))
        playerCard.addView(playerHeader)

        playerView = PlayerView(this).apply {
            useController = true
            resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
            setBackgroundColor(Color.BLACK)
            setShutterBackgroundColor(Color.BLACK)
            controllerAutoShow = true
            controllerShowTimeoutMs = 4500
        }
        playerCard.addView(playerView, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(250)))
        nowPlayingTitle = label("Sua próxima experiência começa aqui", 19f, TEXT, true).apply {
            setPadding(dp(8), dp(15), dp(8), dp(2))
        }
        playerCard.addView(nowPlayingTitle)
        nowPlayingSubtitle = label("Escolha um canal para começar a assistir.", 12f, MUTED).apply {
            setPadding(dp(8), dp(3), dp(8), dp(6))
        }
        playerCard.addView(nowPlayingSubtitle)
        playerActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(8), dp(8), 0)
        }
        statusText = label("Tudo pronto para assistir", 11f, MUTED)
        playerActions.addView(statusText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        retryButton = actionText("REPRODUZIR NOVAMENTE", "Repetir transmissão") {
            currentChannel?.let { playChannel(it) }
        }.apply { visibility = View.GONE }
        playerActions.addView(retryButton)
        fullscreenButton = actionText("⛶", "Alternar tela cheia") { toggleFullscreen() }
        playerActions.addView(fullscreenButton)
        playerCard.addView(playerActions)
        mainContent.addView(playerCard, matchWidth())

        val sectionHead = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(26), dp(2), dp(9))
        }
        val sectionTitles = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sectionTitles.addView(label("Explore os canais", 20f, TEXT, true))
        sectionTitles.addView(label("Encontre algo para assistir agora", 11f, MUTED).apply { setPadding(0, dp(3), 0, 0) })
        sectionHead.addView(sectionTitles, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sectionHead.addView(label("TV AO VIVO  ›", 10f, 0xFF78A8FF.toInt(), true))
        mainContent.addView(sectionHead)

        searchInput = EditText(this).apply {
            hint = "  Buscar canais"
            setSingleLine(true)
            textSize = 14f
            setTextColor(TEXT)
            setHintTextColor(MUTED)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = rounded(0xFF17263B.toInt(), 13)
            setPadding(dp(14), dp(4), dp(14), dp(4))
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = renderChannels()
                override fun afterTextChanged(s: Editable?) = Unit
            })
        }
        mainContent.addView(searchInput, matchWidth())
        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            clipToPadding = false
        }
        categoryList = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(13), 0, dp(13))
        }
        categoryScroll.addView(categoryList)
        mainContent.addView(categoryScroll, matchWidth())
        channelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mainContent.addView(channelList, matchWidth())
        mainScroll.addView(mainContent)
        mainPage.addView(mainScroll, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        setContentView(mainPage)

        val savedFullscreen = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("fullscreen_mode", false)
        if (savedFullscreen) toggleFullscreen()
        renderCategories()
        renderChannels()
    }

    private fun initializePlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("RobTV/1.0 (Android)")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(20_000)
            .setReadTimeoutMs(60_000)
        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(15_000, 60_000, 1_500, 5_000)
            .build()
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(DefaultMediaSourceFactory(httpFactory))
            .setLoadControl(loadControl)
            .build().also { exo ->
                playerView.player = exo
                exo.addListener(object : Player.Listener {
                    override fun onPlaybackStateChanged(playbackState: Int) {
                        if (playbackState == Player.STATE_BUFFERING) {
                            retryButton.visibility = View.GONE
                            showStatus("Conectando à transmissão…")
                        } else if (playbackState == Player.STATE_READY) {
                            retryButton.visibility = View.GONE
                            showStatus("Transmissão em andamento")
                        } else if (playbackState == Player.STATE_ENDED) {
                            showStatus("A transmissão foi encerrada pela fonte.")
                            retryButton.visibility = View.VISIBLE
                        }
                    }

                    override fun onPlayerError(error: PlaybackException) {
                        val httpCode = findHttpStatus(error)
                        val detail = if (httpCode != null) "HTTP " + httpCode else error.errorCodeName
                        showStatus("Não foi possível reproduzir: " + detail)
                        nowPlayingSubtitle.text = "O servidor da transmissão recusou ou encerrou a conexão."
                        retryButton.visibility = View.VISIBLE
                    }
                })
            }
    }

    private fun showPlaylistSettings() {
        val input = EditText(this).apply {
            hint = "https://site.com/minha-lista.m3u"
            setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_PLAYLIST, ""))
            setSingleLine(true)
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val help = label(
            "A lista fica salva nas configurações e não aparece na tela principal. Use somente fontes que você tenha autorização para acessar.",
            12f, MUTED
        )
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(help)
            addView(input, matchWidth().apply { topMargin = dp(14) })
        }
        AlertDialog.Builder(this)
            .setTitle("Fonte de canais")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Remover lista") { _, _ ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_PLAYLIST).apply()
                allChannels = emptyList()
                selectedCategory = "Todos"
                renderCategories()
                renderChannels()
                player?.stop()
                currentChannel = null
                nowPlayingTitle.text = "Escolha um canal"
                nowPlayingSubtitle.text = "A transmissão aparecerá aqui"
                showStatus("Lista removida.")
            }
            .setPositiveButton("Salvar e carregar") { _, _ ->
                val url = input.text.toString().trim()
                if (!url.startsWith("https://", true)) {
                    showStatus("Informe um endereço HTTPS válido.")
                } else {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_PLAYLIST, url).apply()
                    loadPlaylist(url)
                }
            }
            .show()
    }

    private fun loadPlaylist(playlistUrl: String) {
        runOnUiThread {
            showStatus("Buscando canais…")
            channelList.removeAllViews()
        }
        networkExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(playlistUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 20_000
                connection.readTimeout = 30_000
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "RobTV/1.0 (Android)")
                connection.setRequestProperty("Accept", "application/vnd.apple.mpegurl, audio/x-mpegurl, */*")
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("Servidor respondeu HTTP " + code)
                val content = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val channels = M3uParser.parse(content)
                runOnUiThread {
                    allChannels = channels
                    selectedCategory = "Todos"
                    renderCategories()
                    renderChannels()
                    if (channels.isEmpty()) {
                        showStatus("A lista foi aberta, mas não contém canais reconhecidos.")
                    } else {
                        showStatus(channels.size.toString() + " canais carregados.")
                    }
                }
            } catch (error: Exception) {
                runOnUiThread {
                    showStatus("Falha ao carregar a lista: " + (error.message ?: "verifique o endereço"))
                }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun renderCategories() {
        if (!::categoryList.isInitialized) return
        categoryList.removeAllViews()
        val groups = allChannels.mapNotNull { it.group?.trim()?.takeIf { value -> value.isNotBlank() } }
            .distinct().sorted()
        val categories = listOf("Todos", "Favoritos") + groups
        categories.forEach { category ->
            val selected = selectedCategory.equals(category, true)
            val chip = label(category, 12f, if (selected) Color.WHITE else MUTED, selected).apply {
                background = rounded(if (selected) ACCENT else SURFACE_2, 30)
                setPadding(dp(15), dp(9), dp(15), dp(9))
                setOnClickListener {
                    selectedCategory = category
                    renderCategories()
                    renderChannels()
                }
            }
            categoryList.addView(chip, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(8) })
        }
    }

    private fun renderChannels() {
        if (!::channelList.isInitialized) return
        channelList.removeAllViews()
        val query = if (::searchInput.isInitialized) searchInput.text.toString().trim() else ""
        val filtered = allChannels.filter { channel ->
            val matchesQuery = channel.name.contains(query, true) ||
                (channel.group?.contains(query, true) == true)
            val matchesCategory = when (selectedCategory) {
                "Todos" -> true
                "Favoritos" -> favorites.contains(channel.streamUrl)
                else -> channel.group.equals(selectedCategory, true)
            }
            matchesQuery && matchesCategory
        }
        if (filtered.isEmpty()) {
            val message = when {
                allChannels.isEmpty() -> "Sua programação aparecerá aqui. Adicione uma lista M3U nas configurações."
                selectedCategory == "Favoritos" -> "Você ainda não salvou canais favoritos."
                else -> "Nenhum canal encontrado nesta seleção."
            }
            val empty = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.CENTER
                background = rounded(SURFACE, 18)
                setPadding(dp(20), dp(28), dp(20), dp(28))
                addView(label("▣", 28f, 0xFF78A8FF.toInt(), true).apply { gravity = Gravity.CENTER })
                addView(label(message, 13f, MUTED).apply { gravity = Gravity.CENTER; setPadding(0, dp(9), 0, 0) })
            }
            channelList.addView(empty, matchWidth())
            return
        }
        filtered.forEach { channel ->
            // Keep channel numbers stable across category and search filters.
            val channelNumber = allChannels.indexOfFirst { it.streamUrl == channel.streamUrl } + 1
            val selected = currentChannel?.streamUrl == channel.streamUrl
            val row = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
                background = rounded(if (selected) 0xFF172F52.toInt() else 0xFF101B2C.toInt(), 15)
                setPadding(dp(13), dp(10), dp(13), dp(10))
                isFocusable = true
                isFocusableInTouchMode = true
                isClickable = true
                setOnFocusChangeListener { v, hasFocus ->
                    v.background = rounded(if (hasFocus || selected) 0xFF1C3659.toInt() else 0xFF101B2C.toInt(), 15)
                }
            }
            val number = label(String.format(Locale.getDefault(), "%02d", channelNumber), 11f,
                if (selected) 0xFF8BB5FF.toInt() else 0xFF6F829E.toInt(), true).apply {
                gravity = Gravity.CENTER
                layoutParams = LinearLayout.LayoutParams(dp(31), dp(40))
            }
            row.addView(number)
            val logo = label(channel.name.trim().take(1).uppercase(Locale.getDefault()), 18f, Color.WHITE, true).apply {
                gravity = Gravity.CENTER
                background = rounded(if (selected) ACCENT else 0xFF263D60.toInt(), 12)
                layoutParams = LinearLayout.LayoutParams(dp(46), dp(46)).apply {
                    leftMargin = dp(9); rightMargin = dp(13)
                }
            }
            row.addView(logo)
            val details = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            details.addView(label(channel.name, 14f, TEXT, true))
            details.addView(label(channel.group?.takeIf { it.isNotBlank() } ?: "Entretenimento ao vivo",
                10f, MUTED).apply { setPadding(0, dp(4), 0, 0) })
            row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            if (selected) {
                row.addView(label("ASSISTINDO", 9f, GREEN, true).apply {
                    background = rounded(0xFF12352F.toInt(), 20)
                    setPadding(dp(9), dp(7), dp(9), dp(7))
                })
            }
            val favorite = label(if (favorites.contains(channel.streamUrl)) "★" else "☆", 22f,
                if (favorites.contains(channel.streamUrl)) 0xFFFFC857.toInt() else MUTED).apply {
                gravity = Gravity.CENTER
                setPadding(dp(10), dp(5), dp(7), dp(5))
                contentDescription = "Adicionar ou remover favorito"
                setOnClickListener { toggleFavorite(channel) }
            }
            row.addView(favorite)
            row.setOnClickListener { playChannel(channel) }
            channelList.addView(row, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(7) })
        }
    }

    private fun toggleFavorite(channel: Channel) {
        if (!favorites.add(channel.streamUrl)) favorites.remove(channel.streamUrl)
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putStringSet(KEY_FAVORITES, favorites.toSet()).apply()
        renderChannels()
    }

    private fun playChannel(channel: Channel) {
        val exo = player ?: return
        currentChannel = channel
        nowPlayingTitle.text = channel.name
        nowPlayingSubtitle.text = channel.group?.takeIf { it.isNotBlank() } ?: "Transmissão ao vivo"
        retryButton.visibility = View.GONE
        showStatus("Conectando ao canal…")
        try {
            val itemBuilder = MediaItem.Builder().setUri(channel.streamUrl)
            if (channel.streamUrl.substringBefore('?').endsWith(".m3u8", true)) {
                itemBuilder.setMimeType(MimeTypes.APPLICATION_M3U8)
            }
            exo.setMediaItem(itemBuilder.build())
            exo.prepare()
            exo.playWhenReady = true
        } catch (error: Exception) {
            showStatus("Não foi possível iniciar este canal.")
            retryButton.visibility = View.VISIBLE
        }
    }


    private fun toggleFullscreen() {
        if (!::playerCard.isInitialized) return
        isFullscreen = !isFullscreen
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean("fullscreen_mode", isFullscreen).apply()
        if (isFullscreen) {
            (playerCard.parent as? ViewGroup)?.removeView(playerCard)
            mainToolbar.visibility = View.GONE
            mainScroll.visibility = View.GONE
            mainPage.addView(playerCard, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
            playerCard.setPadding(0, 0, 0, 0)
            playerCard.background = rounded(Color.BLACK, 0)
            playerHeader.visibility = View.GONE
            nowPlayingTitle.visibility = View.GONE
            nowPlayingSubtitle.visibility = View.GONE
            playerActions.visibility = View.GONE
            playerView.layoutParams = playerView.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
            window.decorView.systemUiVisibility = (
                View.SYSTEM_UI_FLAG_FULLSCREEN or
                    View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY or
                    View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                )
        } else {
            (playerCard.parent as? ViewGroup)?.removeView(playerCard)
            playerCard.setPadding(dp(9), dp(9), dp(9), dp(13))
            playerCard.background = rounded(SURFACE, 20)
            playerHeader.visibility = View.VISIBLE
            nowPlayingTitle.visibility = View.VISIBLE
            nowPlayingSubtitle.visibility = View.VISIBLE
            playerActions.visibility = View.VISIBLE
            playerView.layoutParams = playerView.layoutParams.apply {
                height = dp(218)
            }
            mainContent.addView(playerCard, 0, matchWidth())
            mainToolbar.visibility = View.VISIBLE
            mainScroll.visibility = View.VISIBLE
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
        fullscreenButton.text = if (isFullscreen) "⤢" else "⛶"
    }

    private fun tuneTypedChannel() {
        if (typedChannelNumber.isBlank()) return
        val number = typedChannelNumber.toIntOrNull()
        typedChannelNumber = ""
        if (number == null || number !in 1..allChannels.size) {
            showStatus("Número de canal inválido.")
            return
        }
        val channel = allChannels[number - 1]
        selectedCategory = "Todos"
        renderCategories()
        renderChannels()
        playChannel(channel)
        showStatus("Canal $number: ${channel.name}")
    }

    private fun changeChannel(step: Int) {
        if (allChannels.isEmpty()) {
            showStatus("Carregue uma lista de canais primeiro.")
            return
        }
        val currentIndex = currentChannel?.let { current ->
            allChannels.indexOfFirst { it.streamUrl == current.streamUrl }
        } ?: -1
        val nextIndex = if (currentIndex < 0) {
            if (step > 0) 0 else allChannels.lastIndex
        } else {
            (currentIndex + step + allChannels.size) % allChannels.size
        }
        playChannel(allChannels[nextIndex])
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action != KeyEvent.ACTION_DOWN || event.repeatCount > 0) {
            return super.dispatchKeyEvent(event)
        }
        when (event.keyCode) {
            KeyEvent.KEYCODE_CHANNEL_UP, KeyEvent.KEYCODE_PAGE_UP -> {
                changeChannel(1); return true
            }
            KeyEvent.KEYCODE_CHANNEL_DOWN, KeyEvent.KEYCODE_PAGE_DOWN -> {
                changeChannel(-1); return true
            }
            KeyEvent.KEYCODE_DPAD_UP -> {
                if (isFullscreen) { changeChannel(-1); return true }
            }
            KeyEvent.KEYCODE_DPAD_DOWN -> {
                if (isFullscreen) { changeChannel(1); return true }
            }
            KeyEvent.KEYCODE_MENU -> {
                toggleFullscreen()
                return true
            }
            KeyEvent.KEYCODE_INFO -> {
                val name = currentChannel?.name ?: "Nenhum canal selecionado"
                showStatus(name)
                if (isFullscreen) playerView.showController()
                return true
            }
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER -> {
                if (isFullscreen) {
                    playerView.showController()
                    return true
                }
            }
            KeyEvent.KEYCODE_0, KeyEvent.KEYCODE_1, KeyEvent.KEYCODE_2,
            KeyEvent.KEYCODE_3, KeyEvent.KEYCODE_4, KeyEvent.KEYCODE_5,
            KeyEvent.KEYCODE_6, KeyEvent.KEYCODE_7, KeyEvent.KEYCODE_8,
            KeyEvent.KEYCODE_9 -> {
                val digit = event.number.toString()
                typedChannelNumber = (typedChannelNumber + digit).takeLast(3)
                showStatus("Selecionar canal: $typedChannelNumber")
                keyHandler.removeCallbacks(channelNumberRunnable)
                keyHandler.postDelayed(channelNumberRunnable, 1_200)
                return true
            }
            KeyEvent.KEYCODE_BACK -> {
                if (isFullscreen) {
                    toggleFullscreen()
                    return true
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    override fun onBackPressed() {
        if (isFullscreen) {
            toggleFullscreen()
        } else {
            super.onBackPressed()
        }
    }

    private fun findHttpStatus(error: Throwable): Int? {
        var current: Throwable? = error
        while (current != null) {
            if (current is HttpDataSource.InvalidResponseCodeException) return current.responseCode
            current = current.cause
        }
        return null
    }

    private fun showStatus(message: String) {
        if (::statusText.isInitialized) statusText.text = message
    }

    private fun label(text: String, size: Float, color: Int, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
        }

    private fun actionText(text: String, description: String, action: () -> Unit) =
        label(text, 14f, TEXT, true).apply {
            gravity = Gravity.CENTER
            background = rounded(SURFACE_2, 12)
            setPadding(dp(13), dp(10), dp(13), dp(10))
            contentDescription = description
            setOnClickListener { action() }
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radius).toFloat()
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()
    private fun matchWidth() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)

    override fun onStart() {
        super.onStart()
        if (::playerView.isInitialized) playerView.player = player
    }

    override fun onStop() {
        player?.playWhenReady = false
        super.onStop()
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        networkExecutor.shutdownNow()
        super.onDestroy()
    }
}
