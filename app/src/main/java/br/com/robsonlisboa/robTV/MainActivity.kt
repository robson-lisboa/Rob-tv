package br.com.robsonlisboa.robTV

import android.app.Activity
import android.app.AlertDialog
import android.app.AlarmManager
import android.app.PendingIntent
import android.app.PictureInPictureParams
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.os.Build
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.util.Rational
import org.json.JSONArray
import org.json.JSONObject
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
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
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
import br.com.robsonlisboa.robTV.model.Program
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.Executors

class MainActivity : Activity() {
    companion object {
        private const val PREFS = "robtv_preferences"
        private const val KEY_PLAYLIST = "playlist_url"
        private const val KEY_PLAYLISTS = "playlist_urls"
        private const val KEY_EPG = "epg_url"
        private const val KEY_FAVORITES = "favorite_streams"
        private const val KEY_REMINDERS = "program_reminders"
        private const val REQUEST_CREATE_BACKUP = 8401
        private const val REQUEST_OPEN_BACKUP = 8402
        private const val REQUEST_RECORD_OUTPUT = 8403
        private const val BG = 0xFF080D18.toInt()
        private const val SURFACE = 0xFF111B2B.toInt()
        private const val SURFACE_2 = 0xFF172338.toInt()
        private const val ACCENT = 0xFFE83E8C.toInt()
        private const val TEXT = 0xFFF4F7FC.toInt()
        private const val MUTED = 0xFF91A1B8.toInt()
        private const val GREEN = 0xFF35C995.toInt()
    }

    private val networkExecutor = Executors.newSingleThreadExecutor()
    private val channelLogoCache = object : android.util.LruCache<String, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int = value.byteCount
    }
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
    private var filteredChannels: List<Channel> = emptyList()
    private var nextChannelIndex = 0
    private var channelNumberFallbacks: Map<String, String> = emptyMap()
    private val channelPageSize = 60
    private var epgPrograms: List<Program> = emptyList()
    private var selectedCategory = "Todos"
    private var currentChannel: Channel? = null
    private var favorites = mutableSetOf<String>()
    private lateinit var mainPage: LinearLayout
    private lateinit var mainToolbar: LinearLayout
    private lateinit var mainScroll: ScrollView
    private lateinit var mainBody: LinearLayout
    private lateinit var navigationRail: LinearLayout
    private lateinit var mainContent: LinearLayout
    private lateinit var playerCard: LinearLayout
    private lateinit var playerHeader: LinearLayout
    private lateinit var playerActions: LinearLayout
    private lateinit var fullscreenButton: TextView
    private lateinit var recordingButton: TextView
    private var recordingChannel: Channel? = null
    private var isRecording = false
    private var recordingReceiverRegistered = false
    private val recordingStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != HlsRecordingService.ACTION_STATE) return
            isRecording = intent.getBooleanExtra(HlsRecordingService.EXTRA_RECORDING, false)
            if (::recordingButton.isInitialized) recordingButton.text = if (isRecording) "■ PARAR" else "● REC"
            intent.getStringExtra(HlsRecordingService.EXTRA_MESSAGE)?.let { showStatus(it) }
        }
    }
    private var isFullscreen = false
    private var typedChannelNumber = ""
    private val keyHandler = Handler(Looper.getMainLooper())
    private val channelNumberRunnable = Runnable { tuneTypedChannel() }
    private val epgRefreshHandler = Handler(Looper.getMainLooper())
    private val epgRefreshRunnable = object : Runnable {
        override fun run() {
            currentChannel?.let { refreshProgramInfo(it) }
            epgRefreshHandler.postDelayed(this, 60_000L)
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        favorites = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_FAVORITES, emptySet())?.toMutableSet() ?: mutableSetOf()
        buildHomeScreen()
        initializePlayer()
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val savedUrls = preferences.getString(KEY_PLAYLISTS, null)
            ?.lineSequence()?.map { it.trim() }?.filter { it.isNotBlank() }?.toList()
            ?: listOfNotNull(preferences.getString(KEY_PLAYLIST, null)?.takeIf { it.isNotBlank() })
        if (savedUrls.isNotEmpty()) loadPlaylists(savedUrls)
        else showStatus("Sua TV começa aqui. Adicione uma ou mais listas nas configurações.")
    }

    private fun buildHomeScreen() {
        mainPage = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(BG)
        }
        mainToolbar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(18), dp(18), dp(14))
        }
        val brand = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        brand.addView(label("ROSA TV", 25f, TEXT, true))
        brand.addView(label("SEU ENTRETENIMENTO", 9f, MUTED, true))
        mainToolbar.addView(brand, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        mainToolbar.addView(actionText("◎", "Configurar guia de programação") { showEpgSettings() })
        mainToolbar.addView(actionText("GUIA", "Abrir guia de programação") { showEpgGuide() })
        mainToolbar.addView(actionText("⇅", "Backup e restauração") { showBackupRestoreDialog() })
        mainToolbar.addView(actionText("⚙", "Configurações") { showPlaylistSettings() })
        mainPage.addView(mainToolbar)

        mainBody = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setBackgroundColor(BG)
        }
        navigationRail = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF0D1422.toInt(), 0)
            setPadding(dp(10), dp(14), dp(10), dp(12))
        }
        mainBody.addView(navigationRail, LinearLayout.LayoutParams(dp(142), ViewGroup.LayoutParams.MATCH_PARENT))
        mainScroll = ScrollView(this).apply {
            isFillViewport = true
            clipToPadding = false
            setPadding(dp(16), 0, dp(16), dp(22))
        }
        mainBody.addView(mainScroll, LinearLayout.LayoutParams(
            0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        mainPage.addView(mainBody, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        mainContent = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        playerCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(SURFACE, 20)
            setPadding(dp(9), dp(9), dp(9), dp(13))
        }
        playerHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(7), dp(5), dp(7), dp(10))
        }
        playerHeader.addView(label("REPRODUZINDO AGORA", 10f, MUTED, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        playerHeader.addView(label("● AO VIVO", 10f, GREEN, true))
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
            ViewGroup.LayoutParams.MATCH_PARENT, dp(218)))
        nowPlayingTitle = label("Escolha um canal", 17f, TEXT, true).apply {
            setPadding(dp(8), dp(13), dp(8), dp(2))
        }
        playerCard.addView(nowPlayingTitle)
        nowPlayingSubtitle = label("A transmissão aparecerá aqui", 12f, MUTED).apply {
            setPadding(dp(8), 0, dp(8), dp(5))
        }
        playerCard.addView(nowPlayingSubtitle)
        playerActions = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(8), dp(7), dp(8), 0)
        }
        statusText = label("Pronto para assistir", 11f, MUTED)
        playerActions.addView(statusText, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        retryButton = actionText("TENTAR NOVAMENTE", "Repetir transmissão") {
            currentChannel?.let { playChannel(it) }
        }.apply { visibility = View.GONE }
        playerActions.addView(retryButton)
        fullscreenButton = actionText("⛶", "Alternar tela cheia") { toggleFullscreen() }
        playerActions.addView(fullscreenButton)
        playerActions.addView(actionText("▣", "Assistir em janela Picture-in-Picture") { enterPlayerPip() })
        recordingButton = actionText("● REC", "Gravar canal HLS sem DRM") { toggleRecording() }
        playerActions.addView(recordingButton)
        playerCard.addView(playerActions)
        mainContent.addView(playerCard, matchWidth())

        val sectionTitle = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(23), dp(2), dp(10))
        }
        sectionTitle.addView(label("Canais", 21f, TEXT, true),
            LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        sectionTitle.addView(label("SUA PROGRAMAÇÃO", 9f, MUTED, true))
        mainContent.addView(sectionTitle)

        searchInput = EditText(this).apply {
            hint = "Buscar canal ou categoria"
            setSingleLine(true)
            textSize = 14f
            setTextColor(TEXT)
            setHintTextColor(MUTED)
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            background = rounded(SURFACE_2, 14)
            setPadding(dp(15), dp(3), dp(15), dp(3))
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
            setPadding(0, dp(13), 0, dp(12))
        }
        categoryScroll.addView(categoryList)
        mainContent.addView(categoryScroll, matchWidth())
        channelList = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        mainContent.addView(channelList, matchWidth())
        mainScroll.setOnScrollChangeListener { _, _, scrollY, _, _ ->
            if (scrollY + mainScroll.height >= mainContent.height - dp(500)) {
                appendMoreChannels()
            }
        }
        mainScroll.addView(mainContent)
        setContentView(mainPage)
        val savedFullscreen = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getBoolean("fullscreen_mode", false)
        if (savedFullscreen) toggleFullscreen()
        renderCategories()
        renderChannels()
        renderNavigationRail()
        navigationRail.getChildAt(1)?.requestFocus()
    }

    private fun renderNavigationRail() {
        if (!::navigationRail.isInitialized) return
        navigationRail.removeAllViews()
        navigationRail.addView(label("MENU", 10f, MUTED, true).apply {
            setPadding(dp(8), dp(5), dp(8), dp(14))
        })
        addNavigationItem("⌂", "Início", true) {
            selectedCategory = "Todos"
            renderCategories(); renderChannels()
            mainScroll.smoothScrollTo(0, 0)
        }
        addNavigationItem("▣", "Ao vivo") {
            selectedCategory = "Todos"
            renderCategories(); renderChannels(); renderNavigationRail()
            mainScroll.post { mainScroll.smoothScrollTo(0, playerCard.top) }
        }
        addNavigationItem("★", "Favoritos") {
            selectedCategory = "Favoritos"
            renderCategories(); renderChannels(); renderNavigationRail()
            mainScroll.post { mainScroll.smoothScrollTo(0, channelList.top) }
        }
        addNavigationItem("▤", "Programação") { showEpgGuide() }
        val separator = View(this).apply { setBackgroundColor(0xFF263247.toInt()) }
        navigationRail.addView(separator, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, dp(1)
        ).apply { topMargin = dp(12); bottomMargin = dp(12) })
        addNavigationItem("＋", "Minha lista") { showPlaylistSettings() }
        addNavigationItem("◎", "Configurar EPG") { showEpgSettings() }
        addNavigationItem("⇅", "Backup e restauração") { showBackupRestoreDialog() }
        addNavigationItem("⚙", "Configurações") { showPlaylistSettings() }
        navigationRail.addView(View(this), LinearLayout.LayoutParams(1, 0, 1f))
        navigationRail.addView(label("ROSA TV", 10f, ACCENT, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(5))
        })
    }

    private fun addNavigationItem(icon: String, title: String, selected: Boolean = false, action: () -> Unit) {
        val item = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(if (selected) 0xFF3B2440.toInt() else Color.TRANSPARENT, 11)
            setPadding(dp(9), dp(12), dp(6), dp(12))
            isFocusable = true
            isFocusableInTouchMode = true
            isClickable = true
            contentDescription = title
            setOnFocusChangeListener { view, hasFocus ->
                view.background = rounded(if (hasFocus || selected) 0xFF63304F.toInt() else Color.TRANSPARENT, 11)
            }
            setOnClickListener { action() }
        }
        item.addView(label(icon, 17f, if (selected) ACCENT else MUTED, true))
        item.addView(label(title, 11f, if (selected) TEXT else MUTED, true).apply {
            setPadding(dp(8), 0, 0, 0)
        })
        navigationRail.addView(item, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { bottomMargin = dp(5) })
    }

    private fun initializePlayer() {
        val httpFactory = DefaultHttpDataSource.Factory()
            .setUserAgent("RosaTV/1.0 (Android)")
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
                    override fun onIsPlayingChanged(isPlaying: Boolean) {
                        playerView.keepScreenOn = isPlaying
                    }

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
                        val explanation = when (httpCode) {
                            401 -> "O servidor exige autenticação. Verifique usuário e senha da lista."
                            403 -> "Acesso negado pelo servidor. O canal pode bloquear este aplicativo ou exigir autorização."
                            404 -> "O endereço do canal não foi encontrado. A lista pode estar desatualizada."
                            408 -> "O servidor demorou para responder. Tente novamente mais tarde."
                            410 -> "Este endereço de transmissão foi removido pelo servidor."
                            429 -> "Muitas solicitações ao servidor. Aguarde antes de tentar novamente."
                            in 500..599 -> "Falha no servidor da transmissão. Tente novamente mais tarde."
                            else -> when (error.errorCodeName) {
                                "ERROR_CODE_IO_NETWORK_CONNECTION_FAILED" ->
                                    "Sem conexão com a internet ou o servidor está indisponível."
                                "ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT",
                                "ERROR_CODE_IO_READ_POSITION_OUT_OF_RANGE" ->
                                    "A conexão expirou ou a transmissão foi interrompida."
                                "ERROR_CODE_PARSING_MANIFEST_MALFORMED",
                                "ERROR_CODE_PARSING_CONTAINER_MALFORMED" ->
                                    "Formato da transmissão inválido ou não compatível."
                                else -> "Falha ao abrir a transmissão. Confira a internet e teste outro canal."
                            }
                        }
                        val detail = if (httpCode != null) "HTTP $httpCode" else error.errorCodeName
                        showStatus("Falha na reprodução: $detail")
                        nowPlayingSubtitle.text = explanation
                        retryButton.visibility = View.VISIBLE
                    }
                })
            }
    }

    private fun showPlaylistSettings() {
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val saved = preferences.getString(KEY_PLAYLISTS, null)
            ?: preferences.getString(KEY_PLAYLIST, "").orEmpty()
        val input = EditText(this).apply {
            hint = "https://servidor.com/lista1.m3u\nhttps://outro-servidor.com/lista2.m3u"
            setText(saved)
            textSize = 14f
            setTextColor(TEXT)
            setHintTextColor(MUTED)
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_VARIATION_URI or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE
            minLines = 4
            maxLines = 8
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = rounded(SURFACE_2, 12)
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(label(
                "Adicione uma URL por linha. Você pode combinar várias listas autorizadas; os canais serão reunidos em uma única biblioteca.",
                12f, MUTED
            ))
            addView(input, matchWidth().apply { topMargin = dp(14) })
        }
        AlertDialog.Builder(this)
            .setTitle("Minhas listas")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Remover todas") { _, _ ->
                preferences.edit().remove(KEY_PLAYLISTS).remove(KEY_PLAYLIST).apply()
                allChannels = emptyList()
                selectedCategory = "Todos"
                renderCategories()
                renderChannels()
                player?.stop()
                currentChannel = null
                nowPlayingTitle.text = "Escolha um canal"
                nowPlayingSubtitle.text = "A transmissão aparecerá aqui"
                showStatus("Todas as listas foram removidas.")
            }
            .setPositiveButton("Salvar e carregar") { _, _ ->
                val urls = input.text.toString().lineSequence()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }
                    .distinct()
                    .toList()
                val invalid = urls.firstOrNull {
                    !it.startsWith("https://", true) && !it.startsWith("http://", true)
                }
                if (urls.isEmpty()) {
                    showStatus("Informe pelo menos uma URL de lista.")
                } else if (invalid != null) {
                    showStatus("Endereço inválido: use URLs HTTP ou HTTPS.")
                } else {
                    preferences.edit()
                        .putString(KEY_PLAYLISTS, urls.joinToString("\n"))
                        .putString(KEY_PLAYLIST, urls.first())
                        .apply()
                    loadPlaylists(urls)
                }
            }
            .show()
    }

    private fun showEpgGuide() {
        if (epgPrograms.isEmpty()) {
            AlertDialog.Builder(this)
                .setTitle("Rosa TV • Guia de programação")
                .setMessage("Nenhum programa foi carregado. Configure uma fonte XMLTV para consultar a programação.")
                .setNegativeButton("Fechar", null)
                .setPositiveButton("Configurar EPG") { _, _ -> showEpgSettings() }
                .show()
            return
        }

        val now = System.currentTimeMillis()
        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(8), dp(16), dp(12))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(container)
        }
        val matchedChannels = allChannels.filter { !it.tvgId.isNullOrBlank() }
            .distinctBy { it.tvgId!!.lowercase(Locale.ROOT) }
            .take(40)

        if (matchedChannels.isEmpty()) {
            container.addView(label(
                "Sua lista não possui tvg-id nos canais. O Rosa TV precisa desse identificador para relacionar a programação XMLTV.",
                13f, MUTED
            ).apply { setPadding(0, dp(12), 0, dp(12)) })
        }

        matchedChannels.forEach { channel ->
            val schedule = epgPrograms
                .filter { it.channelId.equals(channel.tvgId, true) && it.endTimeMillis > now }
                .sortedBy { it.startTimeMillis }
                .take(5)
            if (schedule.isNotEmpty()) {
                container.addView(label(channel.name, 15f, TEXT, true).apply {
                    setPadding(0, dp(14), 0, dp(7))
                })
                schedule.forEach { program ->
                    val isCurrent = program.isOnAir(now)
                    val start = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(java.util.Date(program.startTimeMillis))
                    val end = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
                        .format(java.util.Date(program.endTimeMillis))
                    val card = LinearLayout(this).apply {
                        orientation = LinearLayout.VERTICAL
                        background = rounded(if (isCurrent) 0xFF3B2440.toInt() else SURFACE_2, 12)
                        setPadding(dp(12), dp(10), dp(12), dp(10))
                        isFocusable = true
                        isFocusableInTouchMode = true
                        isClickable = true
                        contentDescription = "Detalhes do programa: ${program.title}"
                        setOnFocusChangeListener { focused, hasFocus ->
                            focused.background = rounded(
                                if (hasFocus) 0xFF63304F.toInt() else if (isCurrent) 0xFF3B2440.toInt() else SURFACE_2,
                                12
                            )
                        }
                        setOnClickListener { showProgramDetails(channel, program) }
                    }
                    val heading = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                    }
                    heading.addView(label("$start – $end", 11f, MUTED, true),
                        LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
                    if (isCurrent) heading.addView(label("AGORA", 10f, GREEN, true))
                    card.addView(heading)
                    card.addView(label(program.title, 13f, TEXT, true).apply {
                        setPadding(0, dp(5), 0, 0)
                    })
                    if (!program.description.isNullOrBlank()) {
                        card.addView(label(program.description!!, 11f, MUTED).apply {
                            maxLines = 2
                            setPadding(0, dp(3), 0, 0)
                        })
                    }
                    if (isCurrent) {
                        val progress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal)
                        val duration = (program.endTimeMillis - program.startTimeMillis).coerceAtLeast(1L)
                        val elapsed = (now - program.startTimeMillis).coerceIn(0L, duration)
                        progress.max = 1000
                        progress.progress = ((elapsed * 1000L) / duration).toInt()
                        card.addView(progress, LinearLayout.LayoutParams(
                            ViewGroup.LayoutParams.MATCH_PARENT, dp(5)
                        ).apply { topMargin = dp(9) })
                    }
                    container.addView(card, LinearLayout.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
                    ).apply { bottomMargin = dp(6) })
                }
            }
        }

        AlertDialog.Builder(this)
            .setTitle("Guia de programação")
            .setView(scroll)
            .setPositiveButton("Fechar", null)
            .show()
    }

    private fun showProgramDetails(channel: Channel, program: Program) {
        val formatter = java.text.SimpleDateFormat("EEEE, dd 'de' MMMM", Locale("pt", "BR"))
        val timeFormatter = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
        val date = formatter.format(java.util.Date(program.startTimeMillis))
        val period = "${timeFormatter.format(java.util.Date(program.startTimeMillis))} – ${timeFormatter.format(java.util.Date(program.endTimeMillis))}"
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(10), dp(22), dp(8))
        }
        details.addView(label(channel.name, 12f, ACCENT, true))
        details.addView(label(date.replaceFirstChar { it.uppercase(Locale("pt", "BR")) }, 12f, MUTED).apply {
            setPadding(0, dp(5), 0, dp(8))
        })
        details.addView(label(period, 14f, TEXT, true))
        if (!program.category.isNullOrBlank()) {
            details.addView(label(program.category!!, 11f, MUTED).apply {
                setPadding(0, dp(7), 0, 0)
            })
        }
        details.addView(label(
            program.description?.takeIf { it.isNotBlank() } ?: "Não há descrição disponível para este programa.",
            13f, TEXT
        ).apply { setPadding(0, dp(12), 0, dp(4)) })
        val reminderId = reminderRequestCode(channel, program)
        val isReminderSet = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_REMINDERS, emptySet())?.contains(reminderId.toString()) == true
        AlertDialog.Builder(this)
            .setTitle(program.title)
            .setView(details)
            .setPositiveButton("Assistir canal") { _, _ -> playChannel(channel) }
            .setNeutralButton(if (isReminderSet) "Cancelar lembrete" else "Lembrar-me") { _, _ ->
                if (isReminderSet) cancelProgramReminder(channel, program)
                else scheduleProgramReminder(channel, program)
            }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun reminderRequestCode(channel: Channel, program: Program): Int =
        (channel.streamUrl + "|" + program.startTimeMillis).hashCode()

    private fun scheduleProgramReminder(channel: Channel, program: Program) {
        if (program.startTimeMillis <= System.currentTimeMillis() + 5_000L) {
            showStatus("Este programa já começou ou está muito próximo do início.")
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7301)
            showStatus("Permita as notificações e toque em Lembrar-me novamente.")
            return
        }
        val requestCode = reminderRequestCode(channel, program)
        val intent = Intent(this, ProgramReminderReceiver::class.java).apply {
            putExtra(ProgramReminderReceiver.EXTRA_CHANNEL, channel.name)
            putExtra(ProgramReminderReceiver.EXTRA_PROGRAM, program.title)
            putExtra(ProgramReminderReceiver.EXTRA_START, program.startTimeMillis)
        }
        val pendingIntent = PendingIntent.getBroadcast(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        val alarmManager = getSystemService(ALARM_SERVICE) as AlarmManager
        val reminderTime = (program.startTimeMillis - 5 * 60_000L)
            .coerceAtLeast(System.currentTimeMillis() + 1_000L)
        alarmManager.set(AlarmManager.RTC_WAKEUP, reminderTime, pendingIntent)
        val reminders = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_REMINDERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        reminders.add(requestCode.toString())
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putStringSet(KEY_REMINDERS, reminders).apply()
        showStatus("Lembrete ativado para ${program.title}. Avisaremos 5 minutos antes.")
    }

    private fun cancelProgramReminder(channel: Channel, program: Program) {
        val requestCode = reminderRequestCode(channel, program)
        val intent = Intent(this, ProgramReminderReceiver::class.java)
        val pendingIntent = PendingIntent.getBroadcast(
            this, requestCode, intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        (getSystemService(ALARM_SERVICE) as AlarmManager).cancel(pendingIntent)
        pendingIntent.cancel()
        val reminders = getSharedPreferences(PREFS, MODE_PRIVATE)
            .getStringSet(KEY_REMINDERS, emptySet())?.toMutableSet() ?: mutableSetOf()
        reminders.remove(requestCode.toString())
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putStringSet(KEY_REMINDERS, reminders).apply()
        showStatus("Lembrete cancelado.")
    }

    private fun showBackupRestoreDialog() {
        AlertDialog.Builder(this)
            .setTitle("Backup e restauração")
            .setMessage("Exporte suas listas, endereço do EPG, favoritos e preferências para um arquivo. Depois, importe esse arquivo para recuperar suas configurações.")
            .setPositiveButton("Exportar backup") { _, _ -> createBackupFile() }
            .setNeutralButton("Importar backup") { _, _ -> openBackupFile() }
            .setNegativeButton("Fechar", null)
            .show()
    }

    private fun createBackupFile() {
        val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
        val playlists = preferences.getString(KEY_PLAYLISTS, null)
            ?: preferences.getString(KEY_PLAYLIST, "").orEmpty()
        val favoriteArray = JSONArray().apply {
            favorites.sorted().forEach { put(it) }
        }
        val playlistArray = JSONArray().apply {
            playlists.lineSequence().map { it.trim() }.filter { it.isNotBlank() }
                .distinct().forEach { put(it) }
        }
        val backup = JSONObject().apply {
            put("format", "rosa-tv-backup")
            put("version", 1)
            put("exportedAt", System.currentTimeMillis())
            put("playlists", playlistArray)
            put("epgUrl", preferences.getString(KEY_EPG, "").orEmpty())
            put("favorites", favoriteArray)
            put("fullscreen", preferences.getBoolean("fullscreen_mode", false))
        }
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
            putExtra(Intent.EXTRA_TITLE, "rosa-tv-backup.json")
        }
        backupExportContent = backup.toString(2)
        startActivityForResult(intent, REQUEST_CREATE_BACKUP)
    }

    private var backupExportContent: String? = null

    private fun openBackupFile() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "application/json"
        }
        startActivityForResult(intent, REQUEST_OPEN_BACKUP)
    }

    private fun restoreBackup(jsonText: String) {
        try {
            val backup = JSONObject(jsonText)
            require(backup.optString("format") == "rosa-tv-backup") {
                "Este arquivo não é um backup da ROSA TV."
            }
            require(backup.optInt("version", -1) == 1) {
                "Versão de backup não compatível."
            }
            val playlistsJson = backup.optJSONArray("playlists") ?: JSONArray()
            val playlists = (0 until playlistsJson.length())
                .map { playlistsJson.getString(it).trim() }
                .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }
                .distinct()
            val epgUrl = backup.optString("epgUrl", "").trim()
            require(epgUrl.isBlank() || epgUrl.startsWith("https://", true) ||
                epgUrl.startsWith("http://", true)) {
                "O endereço do EPG no backup é inválido."
            }
            val favoriteJson = backup.optJSONArray("favorites") ?: JSONArray()
            val restoredFavorites = (0 until favoriteJson.length())
                .map { favoriteJson.getString(it) }
                .filter { it.startsWith("https://", true) || it.startsWith("http://", true) }
                .toSet()
            val preferences = getSharedPreferences(PREFS, MODE_PRIVATE)
            preferences.edit()
                .putString(KEY_PLAYLISTS, playlists.joinToString("\n"))
                .putString(KEY_PLAYLIST, playlists.firstOrNull().orEmpty())
                .putString(KEY_EPG, epgUrl)
                .putStringSet(KEY_FAVORITES, restoredFavorites)
                .putBoolean("fullscreen_mode", backup.optBoolean("fullscreen", false))
                .apply()
            favorites = restoredFavorites.toMutableSet()
            selectedCategory = "Todos"
            renderCategories()
            renderChannels()
            if (epgUrl.isNotBlank()) loadEpgGuide(epgUrl) else {
                epgPrograms = emptyList()
                currentChannel?.let { refreshProgramInfo(it) }
            }
            if (playlists.isNotEmpty()) loadPlaylists(playlists) else {
                allChannels = emptyList()
                renderCategories()
                renderChannels()
                player?.stop()
                currentChannel = null
                nowPlayingTitle.text = "Escolha um canal"
                nowPlayingSubtitle.text = "A transmissão aparecerá aqui"
            }
            showStatus("Backup restaurado. Configurações recuperadas.")
        } catch (error: Exception) {
            showStatus("Não foi possível restaurar: ${error.message ?: "arquivo inválido"}.")
        }
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (resultCode != RESULT_OK) {
            if (requestCode == REQUEST_RECORD_OUTPUT) recordingChannel = null
            return
        }
        val uri = data?.data ?: run {
            if (requestCode == REQUEST_RECORD_OUTPUT) recordingChannel = null
            return
        }
        when (requestCode) {
            REQUEST_CREATE_BACKUP -> {
                val content = backupExportContent ?: return
                try {
                    contentResolver.openOutputStream(uri)?.bufferedWriter(Charsets.UTF_8)?.use {
                        it.write(content)
                    } ?: throw IllegalStateException("Não foi possível abrir o arquivo escolhido.")
                    showStatus("Backup da ROSA TV exportado.")
                } catch (error: Exception) {
                    showStatus("Falha ao exportar backup: ${error.message ?: "erro de gravação"}.")
                } finally {
                    backupExportContent = null
                }
            }
            REQUEST_RECORD_OUTPUT -> {
                val channel = recordingChannel ?: return
                try {
                    val serviceIntent = Intent(this, HlsRecordingService::class.java).apply {
                        action = HlsRecordingService.ACTION_START
                        putExtra(HlsRecordingService.EXTRA_URL, channel.streamUrl)
                        putExtra(HlsRecordingService.EXTRA_OUTPUT, uri.toString())
                        putExtra(HlsRecordingService.EXTRA_CHANNEL, channel.name)
                        addFlags(Intent.FLAG_GRANT_WRITE_URI_PERMISSION or Intent.FLAG_GRANT_READ_URI_PERMISSION)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(serviceIntent)
                    else startService(serviceIntent)
                    showStatus("Preparando gravação: ${channel.name}")
                } catch (error: Exception) {
                    showStatus("Não foi possível iniciar a gravação: ${error.message ?: "erro"}")
                } finally {
                    recordingChannel = null
                }
            }
            REQUEST_OPEN_BACKUP -> {
                try {
                    val content = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                        it.readText()
                    } ?: throw IllegalStateException("Não foi possível ler o arquivo escolhido.")
                    restoreBackup(content)
                } catch (error: Exception) {
                    showStatus("Falha ao ler backup: ${error.message ?: "arquivo inválido"}.")
                }
            }
        }
    }

    private fun showEpgSettings() {
        val input = EditText(this).apply {
            hint = "https://site.com/guia.xml"
            setText(getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_EPG, ""))
            setSingleLine(true)
            textSize = 14f
            inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_URI
            setPadding(dp(14), dp(12), dp(14), dp(12))
        }
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(8), dp(22), 0)
            addView(label("Informe a URL de um guia XMLTV. Os IDs tvg-id da lista M3U serão usados para relacionar os canais.", 12f, MUTED))
            addView(input, matchWidth().apply { topMargin = dp(14) })
        }
        AlertDialog.Builder(this)
            .setTitle("Guia de programação (EPG)")
            .setView(box)
            .setNegativeButton("Cancelar", null)
            .setNeutralButton("Remover guia") { _, _ ->
                getSharedPreferences(PREFS, MODE_PRIVATE).edit().remove(KEY_EPG).apply()
                epgPrograms = emptyList()
                currentChannel?.let { refreshProgramInfo(it) }
                showStatus("Guia de programação removido.")
            }
            .setPositiveButton("Salvar e carregar") { _, _ ->
                val url = input.text.toString().trim()
                if (url.isNotBlank() && !url.startsWith("https://", true) && !url.startsWith("http://", true)) {
                    showStatus("Informe uma URL HTTP ou HTTPS válida.")
                } else if (url.isBlank()) {
                    showStatus("Informe o endereço do guia XMLTV.")
                } else {
                    getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_EPG, url).apply()
                    loadEpgGuide(url)
                }
            }
            .show()
    }

    private fun loadEpgGuide(epgUrl: String) {
        runOnUiThread { showStatus("Carregando guia de programação…") }
        networkExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(epgUrl).openConnection() as HttpURLConnection
                connection.connectTimeout = 20_000
                connection.readTimeout = 45_000
                connection.requestMethod = "GET"
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "RosaTV/1.0 (Android)")
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("Servidor respondeu HTTP " + code)
                val content = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                val parsed = br.com.robsonlisboa.robTV.data.XmltvParser.parse(content)
                runOnUiThread {
                    epgPrograms = parsed
                    currentChannel?.let { refreshProgramInfo(it) }
                    showStatus(parsed.size.toString() + " programas importados do guia.")
                }
            } catch (error: Exception) {
                runOnUiThread { showStatus("Falha ao carregar o EPG: " + (error.message ?: "verifique a URL")) }
            } finally {
                connection?.disconnect()
            }
        }
    }

    private fun refreshProgramInfo(channel: Channel) {
        val id = channel.tvgId?.trim()?.takeIf { it.isNotBlank() }
        if (id == null) {
            nowPlayingSubtitle.text = channel.group?.takeIf { it.isNotBlank() } ?: "Transmissão ao vivo • canal sem tvg-id"
            return
        }
        val now = System.currentTimeMillis()
        val schedule = epgPrograms.filter { it.channelId.equals(id, true) }.sortedBy { it.startTimeMillis }
        val current = schedule.firstOrNull { it.isOnAir(now) }
        val next = schedule.firstOrNull { it.startTimeMillis > now }
        val timeFormat = java.text.SimpleDateFormat("HH:mm", Locale.getDefault())
        nowPlayingSubtitle.text = when {
            current != null && next != null -> "AO VIVO ${timeFormat.format(java.util.Date(current.startTimeMillis))}–${timeFormat.format(java.util.Date(current.endTimeMillis))}  ${current.title}  •  A seguir: ${next.title}"
            current != null -> "AO VIVO • ${current.title}"
            next != null -> "A seguir ${timeFormat.format(java.util.Date(next.startTimeMillis))} • ${next.title}"
            else -> channel.group?.takeIf { it.isNotBlank() } ?: "Sem programação disponível para este canal"
        }
    }

    private fun loadPlaylist(playlistUrl: String) = loadPlaylists(listOf(playlistUrl))

    private fun loadPlaylists(playlistUrls: List<String>) {
        val urls = playlistUrls.map { it.trim() }.filter { it.isNotBlank() }.distinct()
        if (urls.isEmpty()) {
            showStatus("Nenhuma lista configurada.")
            return
        }
        runOnUiThread {
            showStatus("Carregando ${urls.size} lista(s)…")
            channelList.removeAllViews()
        }
        networkExecutor.execute {
            val combined = mutableListOf<Channel>()
            val failures = mutableListOf<String>()
            urls.forEachIndexed { index, playlistUrl ->
                var connection: HttpURLConnection? = null
                try {
                    val parsedUrl = URL(playlistUrl)
                    if (parsedUrl.protocol != "http" && parsedUrl.protocol != "https") {
                        throw IllegalArgumentException("protocolo não permitido")
                    }
                    connection = parsedUrl.openConnection() as HttpURLConnection
                    connection.connectTimeout = 20_000
                    connection.readTimeout = 30_000
                    connection.requestMethod = "GET"
                    connection.instanceFollowRedirects = true
                    connection.setRequestProperty("User-Agent", "RosaTV/1.0 (Android)")
                    connection.setRequestProperty("Accept", "application/vnd.apple.mpegurl, audio/x-mpegurl, */*")
                    val code = connection.responseCode
                    if (code !in 200..299) throw IllegalStateException("HTTP $code")
                    val content = connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                    combined += M3uParser.parse(content)
                } catch (error: Exception) {
                    failures += "Lista ${index + 1}: ${error.message ?: "falha de conexão"}"
                } finally {
                    connection?.disconnect()
                }
            }
            val uniqueChannels = combined.distinctBy { it.streamUrl }
            runOnUiThread {
                allChannels = uniqueChannels
                selectedCategory = "Todos"
                val savedEpg = getSharedPreferences(PREFS, MODE_PRIVATE).getString(KEY_EPG, null)
                if (!savedEpg.isNullOrBlank() && epgPrograms.isEmpty()) loadEpgGuide(savedEpg)
                renderCategories()
                renderChannels()
                when {
                    uniqueChannels.isEmpty() -> showStatus(
                        if (failures.isEmpty()) "As listas não contêm canais reconhecidos."
                        else "Não foi possível carregar as listas. ${failures.joinToString("; ")}"
                    )
                    failures.isNotEmpty() -> showStatus(
                        "${uniqueChannels.size} canais carregados; ${failures.size} lista(s) falharam."
                    )
                    else -> showStatus("${uniqueChannels.size} canais carregados de ${urls.size} lista(s).")
                }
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
        nextChannelIndex = 0

        val query = if (::searchInput.isInitialized) searchInput.text.toString().trim() else ""
        filteredChannels = allChannels.filter { channel ->
            val matchesQuery = channel.name.contains(query, true) ||
                (channel.group?.contains(query, true) == true)
            val matchesCategory = when (selectedCategory) {
                "Todos" -> true
                "Favoritos" -> favorites.contains(channel.streamUrl)
                else -> channel.group.equals(selectedCategory, true)
            }
            matchesQuery && matchesCategory
        }
        channelNumberFallbacks = allChannels.mapIndexed { index, channel ->
            channel.streamUrl to (index + 1).toString()
        }.toMap()

        if (filteredChannels.isEmpty()) {
            val message = when {
                allChannels.isEmpty() -> "Nenhum canal carregado. Abra as configurações para adicionar uma lista."
                selectedCategory == "Favoritos" -> "Você ainda não adicionou favoritos."
                else -> "Nenhum canal encontrado nesta categoria."
            }
            channelList.addView(label(message, 13f, MUTED).apply {
                setPadding(dp(10), dp(22), dp(10), dp(22))
            })
            return
        }
        appendMoreChannels()
    }

    private fun appendMoreChannels() {
        if (!::channelList.isInitialized || nextChannelIndex >= filteredChannels.size) return
        val endIndex = (nextChannelIndex + channelPageSize).coerceAtMost(filteredChannels.size)
        for (index in nextChannelIndex until endIndex) {
            channelList.addView(createChannelRow(filteredChannels[index]))
        }
        nextChannelIndex = endIndex
    }

    private fun createChannelRow(channel: Channel): View {
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(SURFACE, 15)
            setPadding(dp(12), dp(11), dp(12), dp(11))
        }
        val displayNumber = channel.channelNumber?.takeIf { it.isNotBlank() }
            ?: channelNumberFallbacks[channel.streamUrl].orEmpty()
        val logoContainer = FrameLayout(this).apply {
            background = rounded(0xFF263B5C.toInt(), 12)
            clipToOutline = true
            layoutParams = LinearLayout.LayoutParams(dp(52), dp(52))
        }
        val logo = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            contentDescription = "Logo de ${channel.name}"
        }
        val numberFallback = label(displayNumber, 13f, Color.WHITE, true).apply {
            gravity = Gravity.CENTER
        }
        logoContainer.addView(logo, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        logoContainer.addView(numberFallback, FrameLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
        ))
        channel.logoUrl?.let { loadChannelLogo(it, logo, numberFallback) }
        row.isFocusable = true
        row.isFocusableInTouchMode = true
        row.isClickable = true
        row.setOnFocusChangeListener { focusedView, hasFocus ->
            focusedView.background = rounded(if (hasFocus) 0xFF203657.toInt() else SURFACE, 15)
        }
        row.addView(logoContainer)
        val details = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12), 0, dp(5), 0)
        }
        details.addView(label(channel.name, 14f, TEXT, true))
        details.addView(label(channel.group?.takeIf { it.isNotBlank() } ?: "Canal ao vivo", 11f, MUTED))
        row.addView(details, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
        val favorite = label(if (favorites.contains(channel.streamUrl)) "★" else "☆", 24f,
            if (favorites.contains(channel.streamUrl)) 0xFFFFC857.toInt() else MUTED).apply {
            gravity = Gravity.CENTER
            setPadding(dp(8), dp(3), dp(8), dp(3))
            contentDescription = "Adicionar ou remover favorito"
            setOnClickListener { toggleFavorite(channel) }
        }
        row.addView(favorite)
        val play = label("▶", 15f, ACCENT, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(10), dp(10), dp(5), dp(10))
            setOnClickListener { playChannel(channel) }
        }
        row.addView(play)
        row.setOnClickListener { playChannel(channel) }
        return row.apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(8) }
        }
    }

    private fun loadChannelLogo(url: String, target: ImageView, fallback: TextView) {
        val parsed = try { URL(url) } catch (_: Exception) { return }
        if (parsed.protocol != "https" && parsed.protocol != "http") return
        val cached = channelLogoCache.get(url)
        if (cached != null) {
            target.setImageBitmap(cached)
            fallback.visibility = View.GONE
            return
        }
        target.tag = url
        networkExecutor.execute {
            var connection: HttpURLConnection? = null
            try {
                connection = parsed.openConnection() as HttpURLConnection
                connection.connectTimeout = 5_000
                connection.readTimeout = 5_000
                connection.instanceFollowRedirects = true
                connection.setRequestProperty("User-Agent", "RosaTV/1.0 (Android)")
                connection.connect()
                if (connection.responseCode !in 200..299) return@execute
                val bitmap = connection.inputStream.use { BitmapFactory.decodeStream(it) } ?: return@execute
                channelLogoCache.put(url, bitmap)
                runOnUiThread {
                    if (target.tag == url) {
                        target.setImageBitmap(bitmap)
                        fallback.visibility = View.GONE
                    }
                }
            } catch (_: Exception) {
                // O número permanece visível quando o logo não pode ser carregado.
            } finally {
                connection?.disconnect()
            }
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
        refreshProgramInfo(channel)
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


    private fun toggleRecording() {
        if (isRecording) {
            val stopIntent = Intent(this, HlsRecordingService::class.java)
                .setAction(HlsRecordingService.ACTION_STOP)
            startService(stopIntent)
            recordingButton.text = "PARANDO…"
            showStatus("Aguardando o encerramento da gravação.")
            return
        }
        val channel = currentChannel
        if (channel == null) {
            showStatus("Escolha um canal antes de iniciar a gravação.")
            return
        }
        if (!channel.streamUrl.substringBefore('?').endsWith(".m3u8", true)) {
            showStatus("Nesta versão, a gravação aceita somente canais HLS (.m3u8).")
            return
        }
        recordingChannel = channel
        val intent = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
            addCategory(Intent.CATEGORY_OPENABLE)
            type = "video/mp2t"
            putExtra(Intent.EXTRA_TITLE, "rosa-tv-${channel.name.replace(Regex("[^A-Za-z0-9_-]"), "_")}.ts")
        }
        startActivityForResult(intent, REQUEST_RECORD_OUTPUT)
    }

    private fun toggleFullscreen() {
        if (!::playerCard.isInitialized) return
        isFullscreen = !isFullscreen
        getSharedPreferences(PREFS, MODE_PRIVATE).edit()
            .putBoolean("fullscreen_mode", isFullscreen).apply()
        if (isFullscreen) {
            (playerCard.parent as? ViewGroup)?.removeView(playerCard)
            mainToolbar.visibility = View.GONE
            mainBody.visibility = View.GONE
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
            mainBody.visibility = View.VISIBLE
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_VISIBLE
        }
        fullscreenButton.text = if (isFullscreen) "⤢" else "⛶"
    }

    private fun tuneTypedChannel() {
        if (typedChannelNumber.isBlank()) return
        val number = typedChannelNumber.toIntOrNull()
        typedChannelNumber = ""
        if (number == null || number <= 0) {
            showStatus("Número de canal inválido.")
            return
        }
        val channel = allChannels.firstOrNull { it.channelNumber?.toIntOrNull() == number }
            ?: allChannels.getOrNull(number - 1)
        if (channel == null) {
            showStatus("Número de canal não encontrado.")
            return
        }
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

    private fun enterPlayerPip() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            showStatus("Picture-in-Picture exige Android 8.0 ou superior.")
            return
        }
        if (currentChannel == null) {
            showStatus("Inicie um canal antes de abrir a janela flutuante.")
            return
        }
        try {
            val width = playerView.width.coerceAtLeast(16)
            val height = playerView.height.coerceAtLeast(9)
            val params = PictureInPictureParams.Builder()
                .setAspectRatio(Rational(width, height))
                .build()
            enterPictureInPictureMode(params)
        } catch (error: Exception) {
            showStatus("Não foi possível abrir Picture-in-Picture: ${error.message ?: "recurso indisponível"}.")
        }
    }

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            currentChannel != null && !isInPictureInPictureMode) {
            enterPlayerPip()
        }
    }

    override fun onPictureInPictureModeChanged(
        isInPictureInPictureMode: Boolean,
        newConfig: android.content.res.Configuration
    ) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (!::mainToolbar.isInitialized || !::playerCard.isInitialized) return
        if (isInPictureInPictureMode) {
            mainToolbar.visibility = View.GONE
            mainBody.visibility = View.GONE
            (playerCard.parent as? ViewGroup)?.removeView(playerCard)
            mainPage.addView(playerCard, LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT
            ))
            playerCard.setPadding(0, 0, 0, 0)
            playerCard.background = rounded(Color.BLACK, 0)
            playerHeader.visibility = View.GONE
            nowPlayingTitle.visibility = View.GONE
            nowPlayingSubtitle.visibility = View.GONE
            playerActions.visibility = View.GONE
            playerView.layoutParams = playerView.layoutParams.apply {
                height = ViewGroup.LayoutParams.MATCH_PARENT
            }
        } else {
            (playerCard.parent as? ViewGroup)?.removeView(playerCard)
            playerCard.setPadding(dp(9), dp(9), dp(9), dp(13))
            playerCard.background = rounded(SURFACE, 20)
            playerHeader.visibility = View.VISIBLE
            nowPlayingTitle.visibility = View.VISIBLE
            nowPlayingSubtitle.visibility = View.VISIBLE
            playerActions.visibility = View.VISIBLE
            playerView.layoutParams = playerView.layoutParams.apply { height = dp(218) }
            mainContent.addView(playerCard, 0, matchWidth())
            mainToolbar.visibility = View.VISIBLE
            mainBody.visibility = View.VISIBLE
        }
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
            isFocusable = true
            isFocusableInTouchMode = true
            setOnFocusChangeListener { view, hasFocus ->
                view.background = rounded(if (hasFocus) 0xFF63304F.toInt() else SURFACE_2, 12)
            }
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
        isRecording = getSharedPreferences(PREFS, MODE_PRIVATE).getBoolean("recording_active", false)
        if (::recordingButton.isInitialized) recordingButton.text = if (isRecording) "■ PARAR" else "● REC"
        val recordingFilter = IntentFilter(HlsRecordingService.ACTION_STATE)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(recordingStateReceiver, recordingFilter, Context.RECEIVER_NOT_EXPORTED)
        } else {
            @Suppress("DEPRECATION")
            registerReceiver(recordingStateReceiver, recordingFilter)
        }
        recordingReceiverRegistered = true
        if (::playerView.isInitialized) playerView.player = player
        epgRefreshHandler.removeCallbacks(epgRefreshRunnable)
        epgRefreshHandler.post(epgRefreshRunnable)
    }

    override fun onStop() {
        if (recordingReceiverRegistered) {
            unregisterReceiver(recordingStateReceiver)
            recordingReceiverRegistered = false
        }
        epgRefreshHandler.removeCallbacks(epgRefreshRunnable)
        playerView.keepScreenOn = false
        player?.playWhenReady = false
        super.onStop()
    }

    override fun onDestroy() {
        playerView.player = null
        player?.release()
        player = null
        networkExecutor.shutdownNow()
        epgRefreshHandler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
