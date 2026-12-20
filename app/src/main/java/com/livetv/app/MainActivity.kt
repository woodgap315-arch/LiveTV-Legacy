package com.livetv.app

import android.Manifest
import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.text.TextUtils
import android.util.Log
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.view.inputmethod.EditorInfo
import android.widget.AbsListView
import android.widget.AdapterView
import android.widget.BaseAdapter
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ListView
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import android.webkit.CookieManager
import android.webkit.WebChromeClient
import android.webkit.WebChromeClient.CustomViewCallback
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.google.android.exoplayer2.C
import com.google.android.exoplayer2.ExoPlayer
import com.google.android.exoplayer2.DefaultLoadControl
import com.google.android.exoplayer2.MediaItem
import com.google.android.exoplayer2.PlaybackException
import com.google.android.exoplayer2.Player
import com.google.android.exoplayer2.audio.AudioAttributes
import com.google.android.exoplayer2.source.DefaultMediaSourceFactory
import com.google.android.exoplayer2.ui.AspectRatioFrameLayout
import com.google.android.exoplayer2.ui.PlayerView
import com.google.android.exoplayer2.util.MimeTypes
import com.livetv.app.data.LoadOutcome
import com.livetv.app.data.OkHttpDataSourceFactory
import com.livetv.app.data.PlaylistRepository
import com.livetv.app.data.PosterLoader
import com.livetv.app.data.VodUrlHelper
import com.livetv.app.model.Channel
import com.livetv.app.model.VodClass
import com.livetv.app.model.VodDetail
import com.livetv.app.model.VodEpisode
import com.livetv.app.model.VodHome
import com.livetv.app.model.VodItem
import com.livetv.app.model.VodLine
import com.livetv.app.model.VodSite
import java.util.Locale
import java.util.concurrent.Executors

/**
 * 旧版主界面：纯原生 View 实现，最低支持 Android 4.4（API 19）。
 * 不使用 Compose / AndroidX，播放内核为 ExoPlayer 2.19.1。
 */
class MainActivity : Activity() {

    private lateinit var repo: PlaylistRepository
    private lateinit var player: ExoPlayer
    private lateinit var playerView: PlayerView

    private lateinit var root: FrameLayout
    private lateinit var loadingOverlay: LinearLayout
    private lateinit var loadingText: TextView
    private lateinit var buffering: ProgressBar
    private lateinit var emptyOverlay: LinearLayout
    private lateinit var controlsOverlay: FrameLayout
    private lateinit var errorOverlay: FrameLayout
    private lateinit var panelRoot: FrameLayout

    private lateinit var tvChannelName: TextView
    private lateinit var tvChannelSub: TextView
    private lateinit var btnChangeSource: TextView
    private lateinit var btnPrev: TextView
    private lateinit var btnNext: TextView
    private lateinit var btnPlay: TextView
    private lateinit var btnAspect: TextView
    private lateinit var btnEmptyRetry: TextView
    private lateinit var btnVod: TextView

    // ---------- 影视（点播）界面 ----------
    private lateinit var vodPanel: FrameLayout
    private lateinit var tvVodSub: TextView
    private lateinit var vodGroupContainer: LinearLayout
    private lateinit var vodList: ListView
    private lateinit var vodAdapter: VodAdapter
    private lateinit var episodePanel: FrameLayout
    private lateinit var tvEpisodeTitle: TextView
    private lateinit var episodeLineContainer: LinearLayout
    private lateinit var episodeList: ListView
    private lateinit var episodeAdapter: EpisodeAdapter
    private lateinit var btnVodSite: TextView
    private lateinit var btnVodVoice: TextView
    private lateinit var btnVodSearch: TextView
    private lateinit var btnVodPlatform: TextView
    private lateinit var btnVodRefresh: TextView
    private lateinit var btnVodClose: TextView
    private lateinit var btnEpClose: TextView
    private lateinit var vodPager: LinearLayout
    private lateinit var btnVodPrevPage: TextView
    private lateinit var btnVodNextPage: TextView
    private lateinit var tvVodPage: TextView

    // 预览（详情）面板
    private lateinit var previewPanel: FrameLayout
    private lateinit var ivPreviewPoster: ImageView
    private lateinit var tvPreviewTitle: TextView
    private lateinit var tvPreviewMeta: TextView
    private lateinit var tvPreviewDesc: TextView
    private lateinit var btnPreviewPlay: TextView
    private lateinit var btnPreviewEpisode: TextView
    private lateinit var btnPreviewBack: TextView

    // 内置网页版入口（B 站 / 优酷）
    private lateinit var webPanel: FrameLayout
    private lateinit var tvWebTitle: TextView
    private lateinit var btnWebClose: TextView
    private lateinit var webView: WebView
    private var webCustomView: View? = null
    private var webReturnToVod: Boolean = false

    // 语音输入面板（可切换方向：影视 / 直播 / 平台）
    private lateinit var voicePanel: FrameLayout
    private lateinit var voiceDirContainer: LinearLayout
    private lateinit var tvVoiceHint: TextView
    private lateinit var tvVoiceResult: TextView
    private lateinit var btnVoiceStart: TextView
    private lateinit var btnVoiceClose: TextView
    private lateinit var editVoiceCmd: EditText
    private lateinit var btnVoiceRun: TextView
    private lateinit var btnVoiceLive: TextView
    private var voiceDirection: Int = 0
    private var speechRecognizer: SpeechRecognizer? = null
    private var voiceListening: Boolean = false
    private var pendingVoiceSearch: String = ""

    private lateinit var tvPanelSub: TextView
    private lateinit var groupContainer: LinearLayout
    private lateinit var channelList: ListView
    private lateinit var adapter: ChannelAdapter

    private lateinit var errorChannel: TextView
    private lateinit var errorMessage: TextView
    private lateinit var btnRetry: TextView
    private lateinit var btnErrorSource: TextView

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private var liveGeneration = 0
    private var siteGeneration = 0
    private var firstFrameStart = 0L
    private val siteExecutor = Executors.newSingleThreadExecutor()
    private val artExecutor = Executors.newSingleThreadExecutor()
    private val refreshExecutor = Executors.newSingleThreadExecutor()
    private var artJob: java.util.concurrent.Future<*>? = null
    private val postersById = android.util.LruCache<String, String>(300)
    private val vodExecutor = Executors.newSingleThreadExecutor()
    private lateinit var posterLoader: PosterLoader

    // ---------- 影视状态 ----------
    private var vodSites: List<VodSite> = emptyList()
    private var vodSiteIndex: Int = 0
    private var vodClasses: List<VodClass> = emptyList()
    /** 当前分类 id，空字符串表示“最新” */
    private var vodSelectedClass: String = ""
    private var vodSearchKeyword: String = ""
    private val vodItems = ArrayList<VodItem>()
    private var vodPage: Int = 1
    private var vodPageCount: Int = 1
    private var vodLoading: Boolean = false
    private var vodSitesRequested: Boolean = false
    private var vodDetail: VodDetail? = null
    private var vodLineIndex: Int = 0
    private var vodPlayback: VodPlayback? = null
    private var refreshing: Boolean = false

    private var channels: List<Channel> = emptyList()
    private var groups: List<String> = listOf(ALL_GROUP)
    private var selectedGroup: String = ALL_GROUP
    private var currentChannel: Channel? = null
    private var currentUrlIndex: Int = 0
    /** 当前频道播放失败后已自动尝试过的备用线路数（用户手动换台/换源/重试时清零） */
    private var autoSourceTries: Int = 0
    /** 线路“长时间缓冲不出画”超时：直播转圈超过 3 秒自动换下一条线路；影视点播超过 8 秒自动换线路 */
    private var watchdogGraceUsed: Boolean = false
    private val streamWatchdog: Runnable = Runnable {
        val ch = currentChannel ?: return@Runnable
        if (playbackError != null) return@Runnable
        if (player.playbackState == Player.STATE_READY || !player.playWhenReady) return@Runnable
        if (vodPlayback != null) {
            if (retryMovieLine()) return@Runnable
            if (::buffering.isInitialized) buffering.visibility = View.GONE
            val message = "视频加载超时，请重试或换线路"
            playbackError = message
            showError(message)
            return@Runnable
        }
        if (autoSourceTries < minOf(MAX_AUTO_TRIES, ch.urls.size - 1)) {
            autoSourceTries++
            Log.i("LiveTV", "watchdog switch ${currentUrlIndex + 1}->${currentUrlIndex + 2}/${ch.urls.size} ch=${ch.name}")
            playChannel(ch, currentUrlIndex + 1, keepAutoTries = true)
            return@Runnable
        }
        // 没有更多备用线路时再给最后一条线路 5 秒宽限，避免慢网络被误判超时
        if (!watchdogGraceUsed) {
            watchdogGraceUsed = true
            mainHandler.removeCallbacks(streamWatchdog)
            mainHandler.postDelayed(streamWatchdog, 5000)
            return@Runnable
        }
        if (::buffering.isInitialized) buffering.visibility = View.GONE
        val message = "线路加载超时，请换源或换台重试"
        playbackError = message
        showError(message)
    }

    private fun cancelStreamWatchdog() {
        mainHandler.removeCallbacks(streamWatchdog)
    }

    private fun armStreamWatchdog() {
        mainHandler.removeCallbacks(streamWatchdog)
        watchdogGraceUsed = false
        mainHandler.postDelayed(streamWatchdog, if (vodPlayback != null) TuningConfig.VOD_WATCHDOG_MS.toLong() else 3000L)
    }
    private var sourceLabel: String = ""
    private var resizeIndex: Int = 0
    private var loading: Boolean = false
    private var controlsVisible: Boolean = false
    private var isPlaying: Boolean = false
    private var playbackError: String? = null
    private var resumeOnPlay: Boolean = false
    private var dialogShowing: Boolean = false
    private var sourceDialog: AlertDialog? = null

    // ==================== 生命周期 ====================

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TuneLog.init(this)
        Lang.init(this)
        repo = PlaylistRepository(this)
        posterLoader = PosterLoader(this, repo.httpClient)
        resizeIndex = repo.resizeModeIndex.coerceIn(0, RESIZE_MODES.lastIndex)

        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        applyImmersive()

        buildPlayer()
        buildViews()
        setContentView(root)
        Lang.attach(root)

        restoreMovie()
        if (restoring) browsePrefs.edit().clear().apply()
        if (!restoring && browsePrefs.contains("api")) {
            restorePage = browsePrefs.all.toMap()
            browsePrefs.edit().clear().apply()
        }
        loadPlaylist(silent = true)
    }

    /** 正在播放的影视剧集上下文 */
    private data class VodPlayback(
        val title: String,
        val detail: VodDetail,
        val lineIndex: Int,
        val epIndex: Int,
        val origin: VodSite? = null
    ) {
        val line: VodLine get() = detail.lines[lineIndex]
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) applyImmersive()
    }

    @Suppress("DEPRECATION")
    private fun applyImmersive() {
        window.decorView.systemUiVisibility = (
            View.SYSTEM_UI_FLAG_FULLSCREEN or
                View.SYSTEM_UI_FLAG_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_STABLE or
                View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION or
                View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN or
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
            )
    }

    override fun onStart() {
        super.onStart()
        mainHandler.postDelayed(checkpoint, 5000)
        if (resumeOnPlay && ::player.isInitialized) {
            player.play()
        }
        resumeOnPlay = false
        if (currentChannel != null) armStreamWatchdog()
    }

    override fun onStop() {
        mainHandler.removeCallbacks(checkpoint)
        if (isFinishing) {
            resumePrefs.edit().clear().apply()
            browsePrefs.edit().clear().apply()
        } else { saveMovie(); savePage() }
        super.onStop()
        if (voiceListening) stopVoiceListening()
        cancelStreamWatchdog()
        if (::player.isInitialized) {
            resumeOnPlay = player.playWhenReady
            player.pause()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        mainHandler.removeCallbacksAndMessages(null)
        executor.shutdownNow()
        vodExecutor.shutdownNow()
        siteExecutor.shutdownNow()
        backupPool.shutdownNow()
        fastSourcePool.shutdownNow()
        artExecutor.shutdownNow()
        refreshExecutor.shutdownNow()
        posterLoader.close()
        try {
            speechRecognizer?.destroy()
            speechRecognizer = null
            if (::webView.isInitialized) {
                webView.stopLoading()
                webView.destroy()
            }
            if (::player.isInitialized) player.release()
        } catch (_: Throwable) {
        }
    }

    // ==================== 播放器 ====================

    private fun buildPlayer() {
        val httpFactory = OkHttpDataSourceFactory(repo.httpClient, PlaylistRepository.UA)
        val mediaSourceFactory = DefaultMediaSourceFactory(this)
            .setDataSourceFactory(httpFactory)
        player = ExoPlayer.Builder(this)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(
                DefaultLoadControl.Builder()
                    // minBufferMs 必须 >= bufferForPlaybackAfterRebufferMs，否则 ExoPlayer 构造时直接抛异常
                    // 老盒子网络慢：加大缓冲，减少播到一半反复转圈
                    .setBufferDurationsMs(
                        TuningConfig.VOD_BUF_MIN_MS,
                        TuningConfig.VOD_BUF_MAX_MS,
                        TuningConfig.VOD_BUF_PLAY_MS,
                        TuningConfig.VOD_BUF_REBUFFER_MS
                    )
                    .build()
            )
            .build()
        player.setAudioAttributes(
            AudioAttributes.Builder()
                .setUsage(C.USAGE_MEDIA)
                .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
                .build(),
            true
        )
        player.playWhenReady = true

        player.addListener(object : Player.Listener {
            override fun onRenderedFirstFrame() {
                if (firstFrameStart == 0L) return
                val ms = android.os.SystemClock.elapsedRealtime() - firstFrameStart
                Log.i("LiveTVPerf", "firstFrameMs=$ms vod=${vodPlayback != null}")
                TuneLog.log("firstFrameMs=$ms vod=${vodPlayback != null}")
                firstFrameStart = 0L
            }

            override fun onPlaybackStateChanged(playbackState: Int) {
                val isBuffering = playbackState == Player.STATE_BUFFERING
                TuneLog.log("state=$playbackState buffering=$isBuffering vod=${vodPlayback != null}")
                if (::buffering.isInitialized) {
                    buffering.visibility =
                        if (isBuffering && currentChannel != null && playbackError == null) View.VISIBLE
                        else View.GONE
                }
                if (playbackState == Player.STATE_READY) {
                    playbackError = null
                    cancelStreamWatchdog()
                }
                if (playbackState == Player.STATE_ENDED) {
                    mainHandler.post { onPlaybackEnded() }
                }
            }

            override fun onIsPlayingChanged(playing: Boolean) {
                isPlaying = playing
                if (playing) cancelStreamWatchdog()
                if (::btnPlay.isInitialized && controlsVisible) {
                    updateControlLabels()
                }
            }

            override fun onPlayerError(error: PlaybackException) {
                cancelStreamWatchdog()
                Log.i("LiveTV", "onPlayerError code=${error.errorCode} url=${currentChannel?.urls?.getOrNull(currentUrlIndex)} vod=${vodPlayback?.title}")
                TuneLog.log("onPlayerError code=${error.errorCode} vod=${vodPlayback?.title}")
                if (::buffering.isInitialized) buffering.visibility = View.GONE
                // 公开源常有失效线路：先自动换到同频道的下一条线路，全部试完才提示失败
                val ch = currentChannel
                if (ch != null && autoSourceTries < minOf(MAX_AUTO_TRIES, ch.urls.size - 1)) {
                    autoSourceTries++
                    playChannel(ch, currentUrlIndex + 1, keepAutoTries = true)
                    return
                }
                if (retryMovieLine()) return
                val message = friendlyError(error)
                playbackError = message
                showError(message)
            }
        })
    }

    private fun buildMediaItem(url: String): MediaItem {
        val path = url.substringBefore('?').substringBefore('#').lowercase()
        val progressive = path.endsWith(".mp4") ||
            path.endsWith(".webm") ||
            path.endsWith(".mkv") ||
            path.endsWith(".ts") ||
            path.endsWith(".flv")
        val builder = MediaItem.Builder().setUri(url)
        if (!progressive) {
            builder.setMimeType(MimeTypes.APPLICATION_M3U8)
        }
        return builder.build()
    }

    private fun friendlyError(error: PlaybackException): String {
        return when (error.errorCode) {
            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED ->
                "网络连接失败，请检查网络或直播源地址"

            PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT ->
                "连接超时，直播源暂时无法访问"

            PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS ->
                "直播源返回错误状态码，可能已失效"

            PlaybackException.ERROR_CODE_IO_FILE_NOT_FOUND ->
                "直播源不存在（404）"

            PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED,
            PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED,
            PlaybackException.ERROR_CODE_PARSING_MANIFEST_UNSUPPORTED ->
                "直播源格式不受支持或地址已失效"

            PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
            PlaybackException.ERROR_CODE_DECODING_FAILED ->
                "当前设备无法解码该视频流（老盒子建议换 H.264 线路）"

            else -> "播放失败（错误码 ${error.errorCode}）"
        }
    }

    // ==================== 界面搭建 ====================

    private fun buildViews() {
        root = FrameLayout(this)
        root.setBackgroundColor(Color.BLACK)
        root.isFocusable = true
        root.isFocusableInTouchMode = true

        // ---------- 视频画面 ----------
        playerView = PlayerView(this)
        playerView.useController = false
        playerView.resizeMode = RESIZE_MODES[resizeIndex]
        playerView.setShutterBackgroundColor(Color.BLACK)
        try {
            playerView.setKeepContentOnPlayerReset(true)
        } catch (_: Throwable) {
        }
        playerView.player = player
        playerView.isFocusable = false
        playerView.isFocusableInTouchMode = false
        root.addView(playerView, FrameLayout.LayoutParams(MP, MP))
        playerView.setOnClickListener {
            if (!dialogShowing && ::panelRoot.isInitialized && panelRoot.visibility != View.VISIBLE && currentChannel != null) {
                if (controlsVisible) hideControls() else revealControls(true)
            }
        }

        // ---------- 加载中 ----------
        loadingOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setBackgroundColor(c(0xE6000000))
            visibility = View.GONE
        }
        loadingOverlay.addView(ProgressBar(this))
        loadingText = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 16f
            gravity = Gravity.CENTER
        }
        loadingOverlay.addView(
            loadingText,
            LinearLayout.LayoutParams(WC, WC).apply { topMargin = dp(14f) }
        )
        root.addView(loadingOverlay, FrameLayout.LayoutParams(MP, MP))

        // ---------- 缓冲中 ----------
        buffering = ProgressBar(this)
        buffering.visibility = View.GONE
        root.addView(buffering, FrameLayout.LayoutParams(dp(56f), dp(56f), Gravity.CENTER))

        // ---------- 空状态 ----------
        emptyOverlay = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            visibility = View.GONE
        }
        emptyOverlay.addView(TextView(this).apply {
            text = "没有可用的频道"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            gravity = Gravity.CENTER
        })
        emptyOverlay.addView(TextView(this).apply {
            text = "请检查网络，或在“直播源设置”里填入自己的 M3U / TXT 直播列表地址。"
            setTextColor(c(0xFFB9B9C2))
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(20f), dp(8f), dp(20f), dp(16f))
        })
        val emptyRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnEmptyRetry = makeButton("重试")
        val btnEmptySource = makeButton("直播源设置")
        val btnEmptyVod = makeButton("影视")
        emptyRow.addView(btnEmptyRetry)
        emptyRow.addView(
            btnEmptySource,
            LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(12f) }
        )
        emptyRow.addView(
            btnEmptyVod,
            LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(12f) }
        )
        emptyOverlay.addView(emptyRow)
        btnEmptyRetry.setOnClickListener { loadPlaylist() }
        btnEmptySource.setOnClickListener { showSourceDialog() }
        btnEmptyVod.setOnClickListener { showVodPanel() }
        root.addView(emptyOverlay, FrameLayout.LayoutParams(MP, MP))

        // ---------- 控制栏 ----------
        controlsOverlay = FrameLayout(this)
        controlsOverlay.setBackgroundColor(Color.TRANSPARENT)
        controlsOverlay.visibility = View.GONE

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(c(0xAA000000))
            setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        tvChannelName = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        tvChannelSub = TextView(this).apply {
            setTextColor(c(0xFFCFCFD8))
            textSize = 13f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        titleCol.addView(tvChannelName)
        titleCol.addView(tvChannelSub)
        topBar.addView(titleCol, LinearLayout.LayoutParams(0, WC, 1f))

        btnChangeSource = makeButton("换源")
        val btnSource = makeButton("来源")
        val btnList = makeButton("频道列表")
        btnVod = makeButton("影视")
        btnVoiceLive = makeButton("语音")
        topBar.addView(btnChangeSource)
        topBar.addView(btnSource, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(8f) })
        topBar.addView(btnList, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(8f) })
        topBar.addView(btnVod, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(8f) })
        topBar.addView(btnVoiceLive, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(8f) })
        controlsOverlay.addView(topBar, FrameLayout.LayoutParams(MP, WC, Gravity.TOP))

        val centerBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnPrev = makeButton("上一台")
        btnPlay = makeButton("播放")
        btnNext = makeButton("下一台")
        centerBar.addView(btnPrev)
        centerBar.addView(
            btnPlay,
            LinearLayout.LayoutParams(WC, WC).apply {
                leftMargin = dp(16f)
                rightMargin = dp(16f)
            }
        )
        centerBar.addView(btnNext)
        

        val bottomBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setBackgroundColor(c(0xAA000000))
            setPadding(dp(20f), dp(12f), dp(20f), dp(12f))
        }
        btnAspect = makeButton("画面：适应")
        bottomBar.setBackgroundColor(c(0xEC101927))
        bottomBar.addView(centerBar)
        bottomBar.addView(View(this), LinearLayout.LayoutParams(0, 1, 1f))
        bottomBar.addView(btnAspect)
        controlsOverlay.addView(bottomBar, FrameLayout.LayoutParams(MP, WC, Gravity.BOTTOM))

        btnPrev.setOnClickListener { switchChannel(-1) }
        btnNext.setOnClickListener { switchChannel(1) }
        btnPlay.setOnClickListener { togglePlayPause() }
        // 显式指定遥控器上下焦点：按“上”从播放键直达右上角“影视”按钮（老盒子 FocusSearch 不可靠）
        btnPlay.id = View.generateViewId()
        btnVod.id = View.generateViewId()
        btnChangeSource.id = View.generateViewId()
        btnVoiceLive.id = View.generateViewId()
        btnList.id = View.generateViewId()
        btnAspect.nextFocusUpId = btnVoiceLive.id
        btnPrev.nextFocusUpId = btnList.id
        btnNext.nextFocusUpId = btnVod.id
        btnPlay.nextFocusUpId = btnVod.id
        btnVod.nextFocusDownId = btnPlay.id
        btnChangeSource.nextFocusDownId = btnPlay.id
        btnSource.nextFocusDownId = btnPlay.id
        btnList.nextFocusDownId = btnPlay.id
        btnVoiceLive.nextFocusDownId = btnPlay.id
        btnVoiceLive.setOnClickListener { openVoicePanel(if (vodPlayback == null) 1 else 0) }
        btnChangeSource.setOnClickListener {
            val pb = vodPlayback
            if (pb != null) showEpisodePanel(pb.detail) else switchSource()
        }
        btnSource.setOnClickListener { showSourceDialog() }
        btnList.setOnClickListener { showPanel() }
        btnVod.setOnClickListener { showVodPanel() }
        btnAspect.setOnClickListener {
            resizeIndex = (resizeIndex + 1) % RESIZE_MODES.size
            repo.resizeModeIndex = resizeIndex
            playerView.resizeMode = RESIZE_MODES[resizeIndex]
            btnAspect.text = "画面：${RESIZE_LABELS[resizeIndex]}"
            toast("画面比例：${RESIZE_LABELS[resizeIndex]}")
            scheduleHide()
        }
        root.addView(controlsOverlay, FrameLayout.LayoutParams(MP, MP))

        // ---------- 播放失败 ----------
        errorOverlay = FrameLayout(this)
        errorOverlay.setBackgroundColor(c(0x99000000))
        errorOverlay.visibility = View.GONE

        val errCard = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setBackgroundResource(R.drawable.card_bg)
            setPadding(dp(26f), dp(24f), dp(26f), dp(24f))
        }
        errCard.addView(TextView(this).apply {
            text = "播放失败"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        errorChannel = TextView(this).apply {
            setTextColor(c(0xFFFFC107))
            textSize = 16f
            gravity = Gravity.CENTER
            setPadding(0, dp(8f), 0, dp(4f))
        }
        errCard.addView(errorChannel)
        errorMessage = TextView(this).apply {
            setTextColor(c(0xFFC5C5CE))
            textSize = 14f
            gravity = Gravity.CENTER
            maxWidth = dp(520f)
        }
        errCard.addView(errorMessage)

        val errRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnRetry = makeButton("重试")
        btnErrorSource = makeButton("换源")
        val btnErrorNext = makeButton("下一台")
        val btnErrorList = makeButton("频道列表")
        val btnErrorVod = makeButton("影视")
        val btnErrorVoice = makeButton("语音")
        for (b in listOf(btnRetry, btnErrorSource, btnErrorNext, btnErrorList, btnErrorVod, btnErrorVoice)) {
            errRow.addView(
                b,
                LinearLayout.LayoutParams(WC, WC).apply {
                    leftMargin = dp(6f)
                    rightMargin = dp(6f)
                }
            )
        }
        errCard.addView(
            errRow,
            LinearLayout.LayoutParams(WC, WC).apply { topMargin = dp(18f) }
        )
        errorOverlay.addView(errCard, FrameLayout.LayoutParams(WC, WC, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply { bottomMargin = dp(20f) })

        btnRetry.setOnClickListener { retryCurrent() }
        btnErrorSource.setOnClickListener { if (vodPlayback == null) switchSource() else retryMovieLine(true) }
        btnErrorNext.setOnClickListener {
            if (vodPlayback != null) switchVodEpisode(1) else switchChannel(1)
        }
        btnErrorList.setOnClickListener { showPanel() }
        btnErrorVod.setOnClickListener { showVodPanel() }
        btnErrorVoice.setOnClickListener { openVoicePanel(1) }
        root.addView(errorOverlay, FrameLayout.LayoutParams(MP, MP))

        // ---------- 频道列表面板 ----------
        panelRoot = FrameLayout(this)
        panelRoot.setBackgroundResource(R.drawable.panel_bg)
        panelRoot.visibility = View.GONE

        val panelCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(12f), dp(12f), dp(12f), dp(12f))
        }
        val panelHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val panelTitleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        panelTitleCol.addView(TextView(this).apply {
            text = "频道列表"
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        tvPanelSub = TextView(this).apply {
            setTextColor(c(0xFF9C9CA6))
            textSize = 12f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        panelTitleCol.addView(tvPanelSub)
        panelHeader.addView(panelTitleCol, LinearLayout.LayoutParams(0, WC, 1f))

        val btnPanelRefresh = makeButton("刷新", compact = true)
        val btnPanelSource = makeButton("来源", compact = true)
        val btnPanelClose = makeButton("关闭", compact = true)
        panelHeader.addView(btnPanelRefresh)
        panelHeader.addView(
            btnPanelSource,
            LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) }
        )
        panelHeader.addView(
            btnPanelClose,
            LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) }
        )
        panelCol.addView(panelHeader)

        val groupScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        groupContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        groupScroll.addView(groupContainer, FrameLayout.LayoutParams(WC, WC))
        panelCol.addView(
            groupScroll,
            LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(10f) }
        )

        channelList = ListView(this).apply {
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            setCacheColorHint(Color.TRANSPARENT)
            setPadding(0, dp(6f), 0, 0)
            clipToPadding = false
        }
        adapter = ChannelAdapter()
        channelList.adapter = adapter
        panelCol.addView(
            channelList,
            LinearLayout.LayoutParams(MP, 0, 1f).apply { topMargin = dp(6f) }
        )
        panelRoot.addView(panelCol, FrameLayout.LayoutParams(MP, MP))
        root.addView(panelRoot, FrameLayout.LayoutParams(dp(400f), MP, Gravity.RIGHT))

        channelList.setOnItemClickListener { _, _, position, _ ->
            val ch = adapter.items.getOrNull(position) ?: return@setOnItemClickListener
            playChannel(ch, 0)
            hidePanel()
        }
        channelList.setOnItemSelectedListener(object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (adapter.selectedPos != position) {
                    adapter.selectedPos = position
                    adapter.notifyDataSetChanged()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
            }
        })
        btnPanelRefresh.setOnClickListener {
            hidePanel()
            loadPlaylist(successMessage = "已刷新频道列表")
        }
        btnPanelSource.setOnClickListener {
            hidePanel()
            showSourceDialog()
        }
        btnPanelClose.setOnClickListener { hidePanel() }

        buildVodViews()
    }

    // ==================== 影视界面搭建 ====================

    private fun buildVodViews() {
        // ---------- 影视列表（全屏面板） ----------
        vodPanel = FrameLayout(this)
        vodPanel.setBackgroundColor(Color.BLACK)
        vodPanel.visibility = View.GONE

        val vodCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24f), dp(16f), dp(24f), dp(12f))
        }
        val vodHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val vodTitleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        vodTitleCol.addView(TextView(this).apply {
            text = "影视"
            setTextColor(Color.WHITE)
            textSize = 22f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        tvVodSub = TextView(this).apply {
            setTextColor(c(0xFF9C9CA6))
            textSize = 13f
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        vodTitleCol.addView(tvVodSub)
        vodHeader.addView(vodTitleCol, LinearLayout.LayoutParams(0, WC, 1f))

        btnVodVoice = makeButton("语音", compact = true)
        btnVodSearch = makeButton("搜索", compact = true)
        btnVodPlatform = makeButton("平台", compact = true)
        btnVodSite = makeButton("换源", compact = true)
        btnVodRefresh = makeButton("刷新", compact = true)
        btnVodClose = makeButton("关闭", compact = true)
        vodHeader.addView(btnVodVoice)
        vodHeader.addView(btnVodSearch, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) })
        vodHeader.addView(btnVodPlatform, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) })
        vodHeader.addView(btnVodSite, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) })
        vodHeader.addView(btnVodRefresh, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) })
        vodHeader.addView(btnVodClose, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) })
        vodCol.addView(vodHeader)

        val vodGroupScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        vodGroupContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        vodGroupScroll.addView(vodGroupContainer, FrameLayout.LayoutParams(WC, WC))
        vodCol.addView(
            vodGroupScroll,
            LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(10f) }
        )

        vodList = ListView(this).apply {
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = true
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            setCacheColorHint(Color.BLACK)
            setPadding(0, dp(6f), 0, dp(6f))
            clipToPadding = false
        }
        vodAdapter = VodAdapter()
        vodList.adapter = vodAdapter
        vodCol.addView(vodList, LinearLayout.LayoutParams(MP, 0, 1f).apply { topMargin = dp(4f) })

        vodPager = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        btnVodPrevPage = makeButton("上一页", compact = true)
        btnVodNextPage = makeButton("下一页", compact = true)
        tvVodPage = TextView(this).apply {
            text = "第 1/1 页"
            setTextColor(c(0xFFC5C5CE))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(dp(14f), 0, dp(14f), 0)
        }
        vodPager.addView(btnVodPrevPage)
        vodPager.addView(tvVodPage, LinearLayout.LayoutParams(WC, WC))
        vodPager.addView(btnVodNextPage)
        vodCol.addView(vodPager, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(6f) })
        vodCol.addView(TextView(this).apply {
            text = "方向键选海报 · 确定看详情 · 上一页/下一页翻页 · 返回键关闭"
            setTextColor(c(0xFF8A8A94))
            textSize = 12f
            gravity = Gravity.RIGHT
        }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(4f) })
        vodPanel.addView(vodCol, FrameLayout.LayoutParams(MP, MP))
        root.addView(vodPanel, FrameLayout.LayoutParams(MP, MP))

        btnVodSite.setOnClickListener { switchVodSiteRelative(1) }
        btnVodSite.setOnLongClickListener { showVodSiteDialog(); true }
        btnVodVoice.setOnClickListener { openVoicePanel(0) }
        btnVodSearch.setOnClickListener { showVodSearchDialog() }
        btnVodPlatform.setOnClickListener { showVodPlatformDialog() }
        btnVodRefresh.setOnClickListener {
            if (vodSites.isEmpty()) showVodPanel() else loadVodHome(useCache = false)
        }
        btnVodClose.setOnClickListener { hideVodPanel() }
        btnVodPrevPage.setOnClickListener { goVodPage(-1) }
        btnVodNextPage.setOnClickListener { goVodPage(1) }

        val idVodList = vodList.id
        for (b in listOf(btnVodVoice, btnVodSearch, btnVodPlatform, btnVodSite, btnVodRefresh, btnVodClose)) {
            b.nextFocusDownId = idVodList
        }
        btnVodPrevPage.nextFocusUpId = idVodList
        btnVodNextPage.nextFocusUpId = idVodList

        vodList.setOnItemClickListener { _, _, position, _ ->
            // 触摸点击时 position 是“网格行号”，换算成该行第一部的索引
            val item = vodAdapter.items.getOrNull(position * VOD_COLS) ?: return@setOnItemClickListener
            openVodDetail(item)
        }
        vodList.setOnItemSelectedListener(object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (position >= 0 && vodAdapter.selectedPos / VOD_COLS != position)
                    highlightVod(position * VOD_COLS)
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
            }
        })
        // 翻页由底部“上一页/下一页”控制，不再滚动自动追加

        // ---------- 选集面板 ----------
        episodePanel = FrameLayout(this)
        episodePanel.setBackgroundColor(Color.BLACK)
        episodePanel.visibility = View.GONE
        val epCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24f), dp(16f), dp(24f), dp(12f))
        }
        val epHeader = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        tvEpisodeTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 21f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            isSingleLine = true
            ellipsize = TextUtils.TruncateAt.END
        }
        btnEpClose = makeButton("关闭", compact = true)
        epHeader.addView(tvEpisodeTitle, LinearLayout.LayoutParams(0, WC, 1f))
        epHeader.addView(btnEpClose)
        epCol.addView(epHeader)

        val lineScroll = HorizontalScrollView(this).apply { isHorizontalScrollBarEnabled = false }
        episodeLineContainer = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        lineScroll.addView(episodeLineContainer, FrameLayout.LayoutParams(WC, WC))
        epCol.addView(lineScroll, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(10f) })

        episodeList = ListView(this).apply {
            id = View.generateViewId()
            isFocusable = true
            isFocusableInTouchMode = true
            divider = null
            selector = ColorDrawable(Color.TRANSPARENT)
            setCacheColorHint(Color.BLACK)
            setPadding(0, dp(6f), 0, dp(6f))
            clipToPadding = false
        }
        episodeAdapter = EpisodeAdapter()
        episodeList.adapter = episodeAdapter
        epCol.addView(episodeList, LinearLayout.LayoutParams(MP, 0, 1f).apply { topMargin = dp(6f) })
        episodePanel.addView(epCol, FrameLayout.LayoutParams(MP, MP))
        root.addView(episodePanel, FrameLayout.LayoutParams(MP, MP))

        btnEpClose.setOnClickListener { hideEpisodePanel() }
        episodeList.setOnItemClickListener { _, _, position, _ ->
            startVodEpisodeAt(position)
        }
        episodeList.setOnItemSelectedListener(object : AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent: AdapterView<*>?, view: View?, position: Int, id: Long) {
                if (episodeAdapter.selectedPos != position) {
                    episodeAdapter.selectedPos = position
                    episodeAdapter.notifyDataSetChanged()
                }
            }

            override fun onNothingSelected(parent: AdapterView<*>?) {
            }
        })

        buildPreviewPanel()
        webPanel = FrameLayout(this).apply { visibility = View.GONE }
        buildVoicePanel()
    }

    // ---------- 预览（详情）面板：大海报 + 简介 + 播放/选集 ----------
    private fun buildPreviewPanel() {
        previewPanel = FrameLayout(this)
        previewPanel.setBackgroundColor(Color.BLACK)
        previewPanel.visibility = View.GONE
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(dp(40f), dp(28f), dp(40f), dp(22f))
            gravity = Gravity.CENTER_VERTICAL
        }
        ivPreviewPoster = ImageView(this).apply {
            scaleType = ImageView.ScaleType.FIT_CENTER
            setBackgroundColor(c(0xFF1E1E26))
        }
        row.addView(ivPreviewPoster, LinearLayout.LayoutParams(dp(280f), dp(420f)))

        val right = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(32f), 0, 0, 0)
        }
        tvPreviewTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 26f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            maxLines = 2
            ellipsize = TextUtils.TruncateAt.END
        }
        right.addView(tvPreviewTitle)
        tvPreviewMeta = TextView(this).apply {
            setTextColor(c(0xFF64B5F6))
            textSize = 15f
            setPadding(0, dp(8f), 0, dp(10f))
        }
        right.addView(tvPreviewMeta)
        tvPreviewDesc = TextView(this).apply {
            setTextColor(c(0xFFC5C5CE))
            textSize = 15f
            maxLines = 10
            ellipsize = TextUtils.TruncateAt.END
            setLineSpacing(dp(4f).toFloat(), 1f)
        }
        right.addView(tvPreviewDesc, LinearLayout.LayoutParams(MP, 0, 1f))
        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnPreviewPlay = makeButton("播放第1集", compact = false)
        btnPreviewEpisode = makeButton("选集", compact = false)
        btnPreviewBack = makeButton("返回列表", compact = false)
        btnRow.addView(btnPreviewPlay)
        btnRow.addView(btnPreviewEpisode, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(10f) })
        btnRow.addView(btnPreviewBack, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(10f) })
        right.addView(btnRow, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(14f) })

        row.addView(right, LinearLayout.LayoutParams(0, MP, 1f))
        previewPanel.addView(row, FrameLayout.LayoutParams(MP, MP))
        root.addView(previewPanel, FrameLayout.LayoutParams(MP, MP))

        btnPreviewPlay.setOnClickListener { startFirstEpisode() }
        btnPreviewEpisode.setOnClickListener {
            val d = vodDetail ?: return@setOnClickListener
            hidePreviewPanel(restoreFocus = false)
            showEpisodePanel(d)
        }
        btnPreviewBack.setOnClickListener { hidePreviewPanel() }
    }

    // ---------- 内置网页版入口（B 站 / 优酷，方案1） ----------
    private fun buildWebPanel() {
        webPanel = FrameLayout(this)
        webPanel.setBackgroundColor(Color.BLACK)
        webPanel.visibility = View.GONE
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20f), dp(10f), dp(20f), dp(10f))
        }
        tvWebTitle = TextView(this).apply {
            setTextColor(Color.WHITE)
            textSize = 19f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
            isSingleLine = true
        }
        btnWebClose = makeButton("关闭网页", compact = true)
        header.addView(tvWebTitle, LinearLayout.LayoutParams(0, WC, 1f))
        header.addView(btnWebClose)
        col.addView(header, LinearLayout.LayoutParams(MP, WC))
        webView = WebView(this).apply {
            isFocusable = true
            isFocusableInTouchMode = true
            setBackgroundColor(Color.BLACK)
        }
        val ws = webView.settings
        ws.javaScriptEnabled = true
        ws.domStorageEnabled = true
        ws.databaseEnabled = true
        ws.loadWithOverviewMode = true
        ws.useWideViewPort = true
        ws.builtInZoomControls = false
        ws.mediaPlaybackRequiresUserGesture = false
        if (Build.VERSION.SDK_INT >= 21) {
            ws.mixedContentMode = WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            runCatching {
                CookieManager.getInstance().setAcceptCookie(true)
                CookieManager.getInstance().setAcceptThirdPartyCookies(webView, true)
            }
        }
        webView.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, url: String?): Boolean {
                val u = url ?: return false
                if (u.startsWith("http://", true) || u.startsWith("https://", true)) return false
                runCatching {
                    startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(u)))
                }
                return true
            }
        }
        webView.webChromeClient = object : WebChromeClient() {
            override fun onShowCustomView(view: View?, callback: CustomViewCallback?) {
                if (view == null || webCustomView != null) return
                webCustomView = view
                webPanel.addView(view, FrameLayout.LayoutParams(MP, MP))
            }

            override fun onHideCustomView() {
                val v = webCustomView ?: return
                webPanel.removeView(v)
                webCustomView = null
            }
        }
        col.addView(webView, LinearLayout.LayoutParams(MP, 0, 1f))
        webPanel.addView(col, FrameLayout.LayoutParams(MP, MP))
        root.addView(webPanel, FrameLayout.LayoutParams(MP, MP))
        btnWebClose.setOnClickListener { hideWebPanel() }
    }

    // ---------- 语音输入面板：可切换方向（影视 / 直播 / 平台）与对应功能 ----------
    private fun buildVoicePanel() {
        voicePanel = FrameLayout(this)
        voicePanel.setBackgroundColor(Color.BLACK)
        voicePanel.visibility = View.GONE
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(36f), dp(24f), dp(36f), dp(22f))
        }
        val header = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        val titleCol = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        titleCol.addView(TextView(this).apply {
            text = "语音输入"
            setTextColor(Color.WHITE)
            textSize = 24f
            setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        })
        tvVoiceHint = TextView(this).apply {
            setTextColor(c(0xFF9C9CA6))
            textSize = 13f
        }
        titleCol.addView(tvVoiceHint)
        header.addView(titleCol, LinearLayout.LayoutParams(0, WC, 1f))
        btnVoiceClose = makeButton("关闭", compact = true)
        header.addView(btnVoiceClose)
        col.addView(header, LinearLayout.LayoutParams(MP, WC))

        // 方向切换：影视 / 直播 / 平台
        voiceDirContainer = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        col.addView(voiceDirContainer, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(16f) })

        val voiceRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        btnVoiceStart = makeButton("系统识别", big = true)
        tvVoiceResult = TextView(this).apply {
            text = "点“开始说话”后对着遥控器/麦克风说出指令"
            setTextColor(c(0xFFC5C5CE))
            textSize = 17f
            setPadding(dp(20f), 0, 0, 0)
        }
        voiceRow.addView(btnVoiceStart)
        voiceRow.addView(tvVoiceResult, LinearLayout.LayoutParams(0, WC, 1f))
        col.addView(voiceRow, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(18f) })

        val manualRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        editVoiceCmd = EditText(this).apply {
            hint = "遥控器语音输入或打字，完成后点执行"
            setTextColor(Color.WHITE)
            setHintTextColor(c(0xFF77777F))
            textSize = 16f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_DONE
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
            setBackgroundColor(c(0xFF1E1E26))
        }
        btnVoiceRun = makeButton("执行", compact = true)
        manualRow.addView(editVoiceCmd, LinearLayout.LayoutParams(0, WC, 1f))
        manualRow.addView(btnVoiceRun, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(10f) })
        col.addView(manualRow, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(18f) })

        col.addView(TextView(this).apply {
            text = "通用指令：暂停、继续播放、快进30秒、下一集、中央一台、搜索片名"
            setTextColor(c(0xFF8A8A94))
            textSize = 12f
        }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(12f) })
        voicePanel.addView(col, FrameLayout.LayoutParams(MP, MP))
        root.addView(voicePanel, FrameLayout.LayoutParams(MP, MP))

        btnVoiceClose.setOnClickListener { hideVoicePanel() }
        btnVoiceStart.setOnClickListener { toggleVoiceListening() }
        btnVoiceRun.setOnClickListener {
            val text = editVoiceCmd.text.toString().trim()
            if (text.isEmpty()) toast("请输入命令") else handleVoiceText(text)
        }
        editVoiceCmd.addTextChangedListener(object : android.text.TextWatcher {
            override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) {}
            override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) {}
            override fun afterTextChanged(s: android.text.Editable?) {
                mainHandler.removeCallbacks(runRemoteCommand)
                if (isRemoteCommand(s.toString().trim())) mainHandler.postDelayed(runRemoteCommand, 850)
            }
        })
        editVoiceCmd.setOnEditorActionListener { v, _, _ ->
            val text = v.text.toString().trim()
            if (text.isNotEmpty()) handleVoiceText(text) else toast("请输入命令")
            true
        }
    }

    private val voiceHelp = arrayOf(
        "影视：说“搜索 庆余年”“下一页”“上一页”“播放第一个”“打开第二个”",
        "直播：说“CCTV1”“湖南卫视”“下一台”“上一台”“频道列表”“影视”",
        "平台：说“打开哔哩哔哩”“打开优酷”"
    )

    private fun rebuildVoiceDirections() {
        if (!::voiceDirContainer.isInitialized) return
        val names = arrayOf("影视", "直播", "平台")
        voiceDirContainer.removeAllViews()
        for (i in names.indices) {
            val b = makeButton(names[i], compact = false)
            b.setBackgroundResource(if (i == voiceDirection) R.drawable.btn_bg_selected else R.drawable.btn_bg)
            b.setOnClickListener {
                voiceDirection = i
                rebuildVoiceDirections()
                tvVoiceResult.text = "已切换到「${names[i]}」方向"
                btnVoiceStart.requestFocus()
            }
            voiceDirContainer.addView(b, LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(8f) })
        }
        tvVoiceHint.text = voiceHelp[voiceDirection.coerceIn(0, 2)]
    }

    private val runRemoteCommand = Runnable {
        if (!isFinishing && !isDestroyed && hasWindowFocus() && voicePanel.visibility == View.VISIBLE &&
            editVoiceCmd.hasFocus() && !voiceListening &&
            android.view.inputmethod.BaseInputConnection.getComposingSpanStart(editVoiceCmd.text) < 0)
            handleVoiceText(editVoiceCmd.text.toString())
    }

    private fun openVoicePanel(direction: Int) {
        if (!::voicePanel.isInitialized) return
        mainHandler.removeCallbacks(hideRunnable)
        voiceDirection = direction.coerceIn(0, 2)
        rebuildVoiceDirections()
        tvVoiceResult.text = "按遥控器语音键输入，完成后按确定。也可选系统识别。"
        editVoiceCmd.setText("")
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        panelRoot.visibility = View.GONE
        if (::previewPanel.isInitialized) previewPanel.visibility = View.GONE
        if (::episodePanel.isInitialized) episodePanel.visibility = View.GONE
        if (::webPanel.isInitialized) webPanel.visibility = View.GONE
        voicePanel.visibility = View.VISIBLE
        editVoiceCmd.requestFocus()
    }

    private fun hideVoicePanel() {
        if (!::voicePanel.isInitialized || voicePanel.visibility != View.VISIBLE) return
        stopVoiceListening()
        (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
            ?.hideSoftInputFromWindow(editVoiceCmd.windowToken, 0)
        voicePanel.visibility = View.GONE
        when {
            ::webPanel.isInitialized && webPanel.visibility == View.VISIBLE -> root.post { webView.requestFocus() }
            ::vodPanel.isInitialized && vodPanel.visibility == View.VISIBLE -> root.post { vodList.requestFocus() }
            controlsVisible && currentChannel != null -> root.post { if (controlsVisible) btnPlay.requestFocus() }
            else -> root.requestFocus()
        }
    }

    private fun toggleVoiceListening() {
        if (voiceListening) {
            stopVoiceListening()
            tvVoiceResult.text = "已停止聆听"
            return
        }
        if (!runCatching { SpeechRecognizer.isRecognitionAvailable(this) }.getOrDefault(false)) {
            tvVoiceResult.text = "本机没有系统语音识别服务，请在下方输入框手动输入命令"
            try {
                startActivityForResult(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                    putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                }, 1073)
            } catch (_: Exception) {
                tvVoiceResult.text = "请用遥控器在输入框中语音输入，再点执行"
                editVoiceCmd.requestFocus()
            }
            return
        }
        if (Build.VERSION.SDK_INT >= 23 &&
            checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        startVoiceListening()
    }

    private fun startVoiceListening() {
        try {
            val sr = speechRecognizer ?: SpeechRecognizer.createSpeechRecognizer(this).also {
                speechRecognizer = it
            }
            sr.setRecognitionListener(voiceListener)
            val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "zh-CN")
                putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
                putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            }
            voiceListening = true
            btnVoiceStart.text = "正在听…（再按停止）"
            tvVoiceResult.text = "请说出指令…"
            sr.startListening(intent)
            Log.i("LiveTV", "voice startListening dir=$voiceDirection")
        } catch (t: Throwable) {
            voiceListening = false
            btnVoiceStart.text = "系统识别"
            tvVoiceResult.text = "语音识别启动失败：${t.message ?: "未知错误"}，可用下方输入框"
            Log.i("LiveTV", "voice start failed ${t.message}")
        }
    }

    private fun stopVoiceListening() {
        if (voiceListening) {
            runCatching { speechRecognizer?.cancel() }
        }
        voiceListening = false
        if (::btnVoiceStart.isInitialized) btnVoiceStart.text = "系统识别"
    }

    private val voiceListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (::tvVoiceResult.isInitialized) tvVoiceResult.text = "请说出指令…"
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {}

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {}

        override fun onError(error: Int) {
            if (!voiceListening || voicePanel.visibility != View.VISIBLE) return
            voiceListening = false
            if (::btnVoiceStart.isInitialized) btnVoiceStart.text = "系统识别"
            val msg = when (error) {
                SpeechRecognizer.ERROR_AUDIO -> "录音出错"
                SpeechRecognizer.ERROR_CLIENT -> "识别被中断"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "没有麦克风权限"
                SpeechRecognizer.ERROR_NETWORK, SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "语音服务网络异常"
                SpeechRecognizer.ERROR_NO_MATCH -> "没有听清，请再试一次"
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY -> "识别服务忙，稍后再试"
                SpeechRecognizer.ERROR_SERVER -> "语音服务出错"
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "没有检测到说话声"
                else -> "识别失败（$error）"
            }
            if (::tvVoiceResult.isInitialized) tvVoiceResult.text = "识别失败：$msg，可用下方手动输入"
            editVoiceCmd.requestFocus()
        }

        override fun onResults(results: Bundle?) {
            if (!voiceListening || voicePanel.visibility != View.VISIBLE) return
            voiceListening = false
            if (::btnVoiceStart.isInitialized) btnVoiceStart.text = "系统识别"
            val text = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            if (text.isEmpty()) {
                tvVoiceResult.text = "没有识别到内容"
                return
            }
            tvVoiceResult.text = "识别结果：$text"
            Log.i("LiveTV", "voice result=$text dir=$voiceDirection")
            handleVoiceText(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!voiceListening || voicePanel.visibility != View.VISIBLE) return
            val text = partialResults?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim().orEmpty()
            if (text.isNotEmpty() && ::tvVoiceResult.isInitialized) tvVoiceResult.text = "识别中：$text"
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }

    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQ_MIC) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                startVoiceListening()
            } else if (::tvVoiceResult.isInitialized) {
                tvVoiceResult.text = "麦克风权限被拒绝，可用下方输入框手动输入命令"
            }
        }
    }

    /** 把语音/手动输入的文字按当前方向执行 */
    private fun handleVoiceText(raw: String) {
        mainHandler.removeCallbacks(runRemoteCommand)
        val text = raw.trim()
        if (text.isEmpty()) return
        val compact = text.removePrefix("请帮我").removePrefix("帮我").removePrefix("请").replace(Regex("""[\s，。,.!！?？、：:；;“”"'‘’]"""), "")
        if (compact.isEmpty()) return
        Regex("""(?:跳到|跳转到|播放|切换到)?第([0-9一二两三四五六七八九十]+)集""").matchEntire(compact)?.let {
            val pb = vodPlayback
            val index = (parseChineseNumber(it.groupValues[1]) ?: 0) - 1
            if (pb == null || index !in pb.line.episodes.indices) {
                tvVoiceResult.text = "当前剧集不可用，请先播放该片"
            } else {
                hideVoicePanel()
                hideVodPanel()
                playVodEpisode(pb.copy(epIndex = index))
            }
            return
        }
        if (compact in listOf("切换到下一台", "换台", "下一频道")) return handleLiveVoice("下一台")
        if (compact in listOf("切换到上一台", "上一频道")) return handleLiveVoice("上一台")
        if (compact in listOf("打开电影","电影","打开影视","打开点播","影视")) {
            hideVoicePanel()
            showVodPanel()
            return
        }
        if (compact in listOf("换源","换线路","切换线路")) {
            hideVoicePanel()
            if (vodPlayback != null) retryMovieLine(true) else switchSource()
            return
        }
        when (compact) {
            "暂停", "暂停播放", "继续", "继续播放", "恢复播放" -> {
                hideVoicePanel()
                if (compact.startsWith("暂停")) player.pause() else player.play()
                return
            }
            "上一集", "下一集" -> {
                if (vodPlayback == null) { tvVoiceResult.text = "请先播放剧集"; return }
                hideVoicePanel()
                switchVodEpisode(if (compact == "下一集") 1 else -1)
                return
            }
            "下一台", "上一台", "频道列表", "上一个频道", "下一个频道" -> return handleLiveVoice(compact)
        }
        Regex("""(快进|快退|后退)([0-9一二两三四五六七八九十]*)(秒钟|秒|分钟)?""").matchEntire(compact)?.let {
            val (_, action, digits, unit) = it.groupValues
            val n = if (digits.isEmpty()) 10 else parseChineseNumber(digits)
            if (n == null || n !in 1..3600 || !player.isCurrentMediaItemSeekable) {
                tvVoiceResult.text = "请检查时间或确认节目支持快进快退"
                return
            }
            val delta = n * (if (unit == "分钟") 60000L else 1000L) * (if (action == "快进") 1 else -1)
            hideVoicePanel()
            player.seekTo((player.currentPosition + delta).coerceIn(0L, player.duration.takeIf { d -> d > 0 } ?: Long.MAX_VALUE))
            return
        }
        if (compact.startsWith("搜") || compact.startsWith("查找")) return handleVodVoice(compact)
        val channel = compact.replace(Regex("^(切换到|切换至|切换|跳转到|跳到|换到|打开|播放|我想看|看)"), "")
        if (channel.startsWith("中央") || channel.startsWith("央视") || channel.startsWith("CCTV", true)
            || channel.endsWith("卫视")) return handleLiveVoice(channel)

        if (channels.any { normalizeChannelName(it.name) == normalizeChannelName(channel) })
            return handleLiveVoice(channel)
        if (compact.startsWith("我想看") || compact.startsWith("播放") && compact.length > 2)
            return handleVodVoice(compact)
        when (voiceDirection) {
            0 -> handleVodVoice(compact)
            1 -> handleLiveVoice(compact)
            else -> handlePlatformVoice(compact)
        }
    }

    private fun handleVodVoice(compact: String) {
        if (compact.contains("下一页") || compact.contains("下一版") || compact == "下页") {
            if (vodPanel.visibility == View.VISIBLE) { hideVoicePanel(); goVodPage(1) }
            else toast("请先打开影视面板")
            return
        }
        if (compact.contains("上一页") || compact.contains("上一版") || compact == "上页") {
            if (vodPanel.visibility == View.VISIBLE) { hideVoicePanel(); goVodPage(-1) }
            else toast("请先打开影视面板")
            return
        }
        // 打开/播放第 N 个
        Regex("""第([0-9一二两三四五六七八九十]+)个""").find(compact)?.let { m ->
            val n = parseChineseNumber(m.groupValues[1])
            if (n != null && n >= 1 && n <= vodItems.size) {
                val item = vodItems[n - 1]
                hideVoicePanel()
                openVodDetail(item)
            } else {
                tvVoiceResult.text = "当前页没有第 ${m.groupValues[1]} 个影片"
                toast("当前页没有第 ${m.groupValues[1]} 个影片")
            }
            return
        }
        if (compact == "播放" || compact == "播放第一个" || compact == "第一个" || compact == "播放第一集") {
            if (vodItems.isNotEmpty() && (vodDetail == null || vodPanel.visibility == View.VISIBLE)) {
                hideVoicePanel()
                openVodDetail(vodItems[0])
            } else if (vodDetail != null) {
                hideVoicePanel()
                startFirstEpisode()
            } else {
                toast("请先打开影视面板并加载影片")
            }
            return
        }
        // 其余作为片名搜索
        var kw = textCleanForKeyword(compact)
        kw = kw.replace(Regex("""^(搜索|搜一下|搜|查找|查一下|查|找一下|找|我想看|想看|播放|看)"""), "").trim()
        if (kw.isEmpty()) {
            tvVoiceResult.text = "没有听清片名，请再说一次，例如“搜索 庆余年”"
            return
        }
        startVodSearchFromVoice(kw)
    }

    private fun textCleanForKeyword(s: String): String = s.trim()

    private fun startVodSearchFromVoice(keyword: String) {
        if (vodSites.isEmpty()) {
            hideVoicePanel()
            pendingVoiceSearch = keyword
            vodSearchKeyword = keyword
            openWhenReady = true
            prefetchVodSites()
            return
        }
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        panelRoot.visibility = View.GONE
        if (::previewPanel.isInitialized) previewPanel.visibility = View.GONE
        if (::episodePanel.isInitialized) episodePanel.visibility = View.GONE
        if (::webPanel.isInitialized) webPanel.visibility = View.GONE
        hideVoicePanel()
        vodPanel.visibility = View.VISIBLE
        vodSearchKeyword = keyword
        vodSelectedClass = ""
        rebuildVodGroups()
        if (vodLoading) {
            pendingVoiceSearch = keyword
            tvVodSub.text = "等待加载完成后搜索“$keyword”…"
        } else {
            loadVodList("", 1, append = false)
        }
    }

    private fun consumePendingVoiceSearch() {
        val kw = pendingVoiceSearch
        if (kw.isEmpty() || vodLoading) return
        if (vodSearchKeyword != kw) {
            pendingVoiceSearch = ""
            return
        }
        pendingVoiceSearch = ""
        loadVodList("", 1, append = false)
    }

    private fun handleLiveVoice(compact: String) {
        when {
            compact in listOf("下一台","下一个频道","上一台","上一个频道") -> {
                if (channels.isEmpty()) { tvVoiceResult.text = "频道尚未加载"; return }
                hideVoicePanel()
                hideVodPanel()
                val delta = if (compact.startsWith("下")) 1 else -1
                if (vodPlayback == null) switchChannel(delta)
                else playChannel(if (delta > 0) channels.first() else channels.last())
                return
            }
            compact.contains("频道列表") || compact == "列表" -> { hideVoicePanel(); showPanel(); return }
            compact == "影视" || compact.contains("点播") || compact.contains("看电影") -> { hideVoicePanel(); showVodPanel(); return }
        }
        val q = normalizeChannelName(compact)
        if (q.isEmpty()) {
            tvVoiceResult.text = "没有听清频道名，请再说一次"
            return
        }
        val list = channels
        val match = list.firstOrNull { normalizeChannelName(it.name) == q }
            ?: list.firstOrNull { val key = normalizeChannelName(it.name)
                key.isNotEmpty() && (key.contains(q) || q.contains(key)) &&
                    (!q.startsWith("cctv") || q.filter { it.isDigit() } == key.filter { it.isDigit() }) }
            ?: list.firstOrNull { ch ->
                // 支持说“中央一台 / CCTV1”这类叫法
                val digits = q.filter { it.isDigit() }
                digits.isNotEmpty() && normalizeChannelName(ch.name).filter { it.isDigit() } == digits &&
                    (q.contains("cctv") || q.contains("中央")) && normalizeChannelName(ch.name).contains("cctv")
            }
        if (match != null) {
            hideVoicePanel()
            hideVodPanel()
            playChannel(match, 0)
            toast("已切换到 ${match.name}")
        } else {
            tvVoiceResult.text = "没有找到频道：$compact"
            toast("没有找到频道：$compact")
        }
    }

    private fun normalizeChannelName(name: String): String {
        return name.lowercase()
            .replace("cctv-", "cctv").replace("cctv ", "cctv")
            .replace("中央", "cctv").replace("央视", "cctv")
            .replace(Regex("cctv([一二两三四五六七八九十0-9]+)台?")) {
                "cctv" + (parseChineseNumber(it.groupValues[1]) ?: it.groupValues[1])
            }
            .replace(Regex("""[^a-z0-9\u4e00-\u9fa5]"""), "")
    }

    private fun handlePlatformVoice(compact: String) {
        when {
            compact.contains("哔哩") || compact.contains("比利") || compact.contains("b站", true) ||
                compact.contains("bilibili", true) || compact == "b站" -> {
                hideVoicePanel()
                openWebPanel("哔哩哔哩", "https://m.bilibili.com/")
            }
            compact.contains("优酷") || compact.contains("youku", true) -> {
                hideVoicePanel()
                openWebPanel("优酷", "https://m.youku.com/")
            }
            else -> {
                tvVoiceResult.text = "目前支持：哔哩哔哩、优酷（说“打开哔哩哔哩”试试）"
                toast("目前支持：哔哩哔哩、优酷")
            }
        }
    }

    private fun parseChineseNumber(s: String): Int? {
        s.toIntOrNull()?.let { return it }
        val map = mapOf('零' to 0, '一' to 1, '二' to 2, '两' to 2, '三' to 3, '四' to 4,
            '五' to 5, '六' to 6, '七' to 7, '八' to 8, '九' to 9)
        if (s == "十") return 10
        if (s.length == 1) return map[s[0]]
        if (s.length == 2 && s[0] == '十') return 10 + (map[s[1]] ?: return null)
        if (s.length == 2 && s[1] == '十') return (map[s[0]] ?: return null) * 10
        if (s.length == 3 && s[1] == '十') return (map[s[0]] ?: return null) * 10 + (map[s[2]] ?: return null)
        return null
    }

    // ==================== 视图小工具 ====================

    private fun dp(v: Float): Int = (v * resources.displayMetrics.density + 0.5f).toInt()

    private fun c(hex: Long): Int = hex.toInt()

    private fun makeButton(text: String, big: Boolean = false, compact: Boolean = false): TextView {
        val tv = TextView(this)
        tv.text = text
        tv.gravity = Gravity.CENTER
        tv.setTextColor(Color.WHITE)
        tv.textSize = if (big) 20f else if (compact) 14f else 15f
        tv.setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        tv.setBackgroundResource(R.drawable.btn_bg)
        tv.isFocusable = true
        tv.isClickable = true
        tv.isSingleLine = true
        val h = if (big) 26 else if (compact) 12 else 16
        val v = if (big) 13 else if (compact) 6 else 9
        tv.setPadding(dp(h.toFloat()), dp(v.toFloat()), dp(h.toFloat()), dp(v.toFloat()))
        tv.setOnFocusChangeListener { view, hasFocus ->
            (view as TextView).setTextColor(if (hasFocus) Color.BLACK else Color.WHITE)
        }
        return tv
    }

    private fun toast(msg: String) {
        Toast.makeText(this, Lang.t(msg), Toast.LENGTH_SHORT).show()
    }

    // ==================== 播放逻辑 ====================

    private fun visibleChannels(): List<Channel> =
        if (selectedGroup == ALL_GROUP) channels else channels.filter { it.group == selectedGroup }

    private fun startPlayback(channel: Channel, urlIndex: Int) {
        val safeIndex = urlIndex.coerceIn(0, channel.urls.lastIndex)
        currentChannel = channel
        currentUrlIndex = safeIndex
        playbackError = null
        hideError()
        buffering.visibility = View.VISIBLE
        firstFrameStart = android.os.SystemClock.elapsedRealtime()
        val media = buildMediaItem(channel.urls[safeIndex])
        if (vodPlayback != null && resumeMs > 0) player.setMediaItem(media, resumeMs)
        else player.setMediaItem(media)
        resumeMs = 0
        player.prepare()
        player.playWhenReady = true
        armStreamWatchdog()
        revealControls(true)
        refreshPanelIfVisible()
    }

    private fun playChannel(channel: Channel, urlIndex: Int = 0, keepAutoTries: Boolean = false) {
        if (channel.urls.isEmpty()) return
        // 换台或用户手动重试/换源时清零自动兜底计数；自动换线路时保留
        if (!keepAutoTries || currentChannel?.id != channel.id) autoSourceTries = 0
        if (!keepAutoTries) {
            if (vodPlayback != null) resumePrefs.edit().clear().apply()
            vodPlayback = null
            repo.lastChannelName = channel.name
        }
        startPlayback(channel, urlIndex)
    }

    private fun switchChannel(delta: Int) {
        if (vodPlayback != null) {
            switchVodEpisode(delta)
            return
        }
        val list = visibleChannels()
        if (list.isEmpty()) return
        val index = list.indexOfFirst { it.id == currentChannel?.id }
        val nextIndex = if (index < 0) {
            if (delta >= 0) 0 else list.lastIndex
        } else {
            (index + delta + list.size) % list.size
        }
        playChannel(list[nextIndex], 0)
    }

    private fun retryCurrent() {
        val pb = vodPlayback
        if (pb != null) {
            playVodEpisode(pb)
            return
        }
        val ch = currentChannel ?: return
        playChannel(ch, currentUrlIndex)
    }

    private fun switchSource() {
        val ch = currentChannel ?: return
        if (ch.urls.size <= 1) return
        val next = (currentUrlIndex + 1) % ch.urls.size
        playChannel(ch, next)
        toast("已切换到线路 ${next + 1}/${ch.urls.size}")
    }

    private fun togglePlayPause() {
        val ch = currentChannel ?: return
        if (playbackError != null) {
            retryCurrent()
            return
        }
        when (player.playbackState) {
            Player.STATE_IDLE, Player.STATE_ENDED -> playChannel(ch, currentUrlIndex)
            else -> if (player.playWhenReady) player.pause() else player.play()
        }
        if (controlsVisible) {
            updateControlLabels()
            scheduleHide()
        }
    }

    // ==================== 频道数据加载 ====================

    private fun loadPlaylist(silent: Boolean = false, successMessage: String? = null, useCache: Boolean = true) {
        if (loading) return
        val generation = ++liveGeneration
        prefetchVodSites()
        loading = true
        playbackError = null
        hideError()
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        mainHandler.removeCallbacks(hideRunnable)
        buffering.visibility = View.GONE
        loadingOverlay.visibility = View.VISIBLE
        loadingText.text = "正在并发加载直播源…"

        executor.execute {
            val cached = if (useCache) runCatching { repo.loadCachedChannels() }.getOrNull() else null
            if (cached != null && cached.channels.isNotEmpty()) {
                mainHandler.post {
                    if (isFinishing || isDestroyed) return@post
                    loading = false
                    loadingOverlay.visibility = View.GONE
                    applyOutcome(cached)
                    refreshPlaylistInBackground(successMessage)
                    prefetchVodSites()
                }
                return@execute
            }
            val outcome = try {
                repo.loadPlaylist { early ->
                    mainHandler.post {
                        if (isFinishing || isDestroyed || !loading) return@post
                        loading = false
                        loadingOverlay.visibility = View.GONE
                        applyOutcome(early)
                        prefetchVodSites()
                    }
                }
            } catch (t: Throwable) {
                LoadOutcome(emptyList(), "", true, t.message ?: t.javaClass.simpleName)
            }
            mainHandler.post {
                if (isFinishing || isDestroyed || generation != liveGeneration) return@post
                if (loading) loadingOverlay.visibility = View.GONE
                loading = false
                if (outcome.channels.isNotEmpty() || channels.isEmpty()) applyOutcome(outcome)
                val msg = when {
                    outcome.channels.isEmpty() ->
                        "频道加载失败：${outcome.error ?: "未知错误"}"

                    outcome.fromCache && outcome.error != null ->
                        "网络源暂不可用，已使用${outcome.sourceLabel}"

                    successMessage != null -> successMessage
                    silent -> null
                    else -> "已加载 ${outcome.channels.size} 个频道（${outcome.sourceLabel}）"
                }
                if (msg != null) toast(msg)
                prefetchVodSites()
            }
        }
    }

    /** 后台刷新直播源：成功后原地更新频道（当前频道线路没变就不重播） */
    private fun refreshPlaylistInBackground(successMessage: String?) {
        if (refreshing) return
        refreshing = true
        val generation = liveGeneration
        executor.execute {
            val outcome = try {
                repo.loadPlaylist()
            } catch (t: Throwable) {
                null
            }
            mainHandler.post {
                refreshing = false
                if (isFinishing || isDestroyed || generation != liveGeneration || outcome == null) return@post
                if (outcome.channels.isNotEmpty()) {
                    applyOutcome(outcome)
                    if (successMessage != null) toast(successMessage)
                } else if (successMessage != null) {
                    toast("刷新失败：${outcome.error ?: "网络不可用"}")
                }
            }
        }
    }

    private var openWhenReady = false
    private fun prefetchVodSites() {
        if (vodSites.isNotEmpty() || vodSitesRequested) {
            resumePageIfReady()
            return
        }
        vodSitesRequested = true
        val generation = ++siteGeneration
        siteExecutor.execute {
            val sites = withBackups(runCatching { repo.loadVodSites() }.getOrDefault(emptyList()))
            mainHandler.post {
                if (generation != siteGeneration || isFinishing || isDestroyed) return@post
                vodSitesRequested = false
                if (sites.isNotEmpty() && vodSites.isEmpty()) {
                    vodSites = sites
                    vodSiteIndex = sites.indexOfFirst { it.api == repo.lastVodSiteApi }.coerceAtLeast(0)
                }
                resumePageIfReady()
                if (openWhenReady) {
                    openWhenReady = false
                    loadingOverlay.visibility = View.GONE
                    if (vodSites.isEmpty()) toast("没有可用的影视源，请检查来源")
                    else openVodPanel()
                }
            }
        }
    }

    private fun applyOutcome(outcome: LoadOutcome) {
        channels = outcome.channels
        groups = listOf(ALL_GROUP) + channels.map { it.group }.distinct()
        if (selectedGroup !in groups) selectedGroup = ALL_GROUP
        sourceLabel = outcome.sourceLabel

        if (channels.isEmpty()) {
            if (vodPlayback != null) return
            controlsVisible = false
            controlsOverlay.visibility = View.GONE
            errorOverlay.visibility = View.GONE
            emptyOverlay.visibility = View.VISIBLE
            root.post { btnEmptyRetry.requestFocus() }
            return
        }
        emptyOverlay.visibility = View.GONE
        // 正在看影视时刷新直播列表：不打断当前点播
        if (vodPlayback != null) {
            refreshPanelIfVisible()
            return
        }

        val playingName = currentChannel?.name
        val oldUrls = currentChannel?.urls
        val stillThere = channels.firstOrNull { it.name == playingName }
        if (stillThere != null) {
            currentChannel = stillThere
            // 后台刷新只是补充/更新线路表：正在播的流不要打断重连，只有出错或还没开始播时才重播
            val needRestart = oldUrls.isNullOrEmpty() ||
                playbackError != null ||
                player.playbackState == Player.STATE_IDLE ||
                player.playbackState == Player.STATE_ENDED
            if (needRestart) {
                playChannel(stillThere, 0)
            } else {
                currentUrlIndex = stillThere.urls.indexOf(oldUrls?.getOrNull(currentUrlIndex)).coerceAtLeast(0)
                revealControls(false)
            }
        } else {
            val last = repo.lastChannelName
            val start = channels.firstOrNull { it.name == last }
                ?: channels.firstOrNull {
                    Regex("(?i)CCTV[- ]?1(\\D|$)").containsMatchIn(it.name)
                }
                ?: channels.first()
            playChannel(start, 0)
        }
        refreshPanelIfVisible()
    }

    // ==================== 控制栏显隐 ====================

    private val hideRunnable = Runnable {
        if (panelRoot.visibility == View.VISIBLE || dialogShowing || loading) return@Runnable
        hideControls()
    }

    private fun scheduleHide() {
        mainHandler.removeCallbacks(hideRunnable)
        mainHandler.postDelayed(hideRunnable, 4500L)
    }

    private fun revealControls(focusPlay: Boolean = false) {
        if (loading || channels.isEmpty() || playbackError != null) return
        controlsVisible = true
        controlsOverlay.visibility = View.VISIBLE
        updateControlLabels()
        scheduleHide()
        if (focusPlay) {
            root.post {
                if (!isVodOverlayVisible() && controlsVisible && panelRoot.visibility != View.VISIBLE && !dialogShowing) {
                    btnPlay.requestFocus()
                }
            }
        }
    }

    private fun hideControls() {
        mainHandler.removeCallbacks(hideRunnable)
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        if (panelRoot.visibility != View.VISIBLE && !dialogShowing) {
            root.requestFocus()
        }
    }

    private fun updateControlLabels() {
        val pb = vodPlayback
        val ch = currentChannel
        btnPrev.text = if (pb == null) "上一台" else "上一集"
        btnNext.text = if (pb == null) "下一台" else "下一集"
        btnPlay.text = if (isPlaying) "暂停" else "播放"
        btnAspect.text = "画面：${RESIZE_LABELS[resizeIndex]}"
        if (pb != null) {
            tvChannelName.text = pb.title
            tvChannelSub.text = "影视 · 第${pb.epIndex + 1}/${pb.line.episodes.size}集 · ${pb.line.name}"
            btnChangeSource.visibility = View.VISIBLE
            btnChangeSource.text = "选集"
            return
        }
        tvChannelName.text = ch?.name ?: "未选择频道"
        tvChannelSub.text = if (ch == null) "" else buildString {
            append(ch.group)
            append(" · 线路 ${currentUrlIndex + 1}/${ch.urls.size}")
            if (sourceLabel.isNotEmpty()) append(" · $sourceLabel")
        }
        if (ch != null && ch.urls.size > 1) {
            btnChangeSource.visibility = View.VISIBLE
            btnChangeSource.text = "换源 ${currentUrlIndex + 1}/${ch.urls.size}"
        } else {
            btnChangeSource.visibility = View.GONE
        }
    }

    // ==================== 错误提示 ====================

    private fun showError(message: String) {
        mainHandler.removeCallbacks(hideRunnable)
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        buffering.visibility = View.GONE
        errorChannel.text = currentChannel?.name ?: ""
        errorMessage.text = message
        TuneLog.log("errorDialog msg=$message vod=${vodPlayback?.title}")
        val ch = currentChannel
        if ((vodPlayback?.detail?.lines?.size ?: 0) > 1) {
            btnErrorSource.visibility = View.VISIBLE
            btnErrorSource.text = "切换线路"
        } else if (ch != null && ch.urls.size > 1) {
            btnErrorSource.visibility = View.VISIBLE
            btnErrorSource.text = "换源（${currentUrlIndex + 1}/${ch.urls.size}）"
        } else {
            btnErrorSource.visibility = View.GONE
        }
        errorOverlay.visibility = View.VISIBLE
        root.post { btnRetry.requestFocus() }
    }

    private fun hideError() {
        if (::errorOverlay.isInitialized) errorOverlay.visibility = View.GONE
    }

    // ==================== 频道列表面板 ====================

    private fun showPanel() {
        if (channels.isEmpty()) return
        mainHandler.removeCallbacks(hideRunnable)
        panelRoot.visibility = View.VISIBLE
        rebuildGroupButtons()
        refreshChannelList()
        root.post { channelList.requestFocus() }
    }

    private fun hidePanel() {
        panelRoot.visibility = View.GONE
        when {
            playbackError != null -> root.post { btnRetry.requestFocus() }
            controlsVisible -> {
                revealControls(true)
            }

            else -> root.requestFocus()
        }
    }

    private fun refreshPanelIfVisible() {
        if (::panelRoot.isInitialized && panelRoot.visibility == View.VISIBLE) {
            rebuildGroupButtons()
            refreshChannelList()
        }
    }

    private fun rebuildGroupButtons() {
        groupContainer.removeAllViews()
        for (g in groups) {
            val b = makeButton(g, compact = true)
            b.setBackgroundResource(
                if (g == selectedGroup) R.drawable.btn_bg_selected else R.drawable.btn_bg
            )
            b.setOnClickListener {
                selectedGroup = g
                rebuildGroupButtons()
                refreshChannelList()
                channelList.requestFocus()
            }
            groupContainer.addView(
                b,
                LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(6f) }
            )
        }
    }

    private fun refreshChannelList() {
        val list = visibleChannels()
        adapter.items = list
        adapter.selectedPos = list.indexOfFirst { it.id == currentChannel?.id }
        adapter.notifyDataSetChanged()
        channelList.setSelection(adapter.selectedPos.coerceAtLeast(0))
        tvPanelSub.text = "共 ${list.size} 个频道 · $sourceLabel"
    }

    private inner class ChannelAdapter : BaseAdapter() {
        var items: List<Channel> = emptyList()
        var selectedPos: Int = -1

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): Any = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val ch = items[position]
            val selected = position == selectedPos
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(10f), dp(9f), dp(10f), dp(9f))
            row.setBackgroundColor(if (selected) c(0xFFFFC107) else Color.TRANSPARENT)

            val fg = if (selected) Color.BLACK else Color.WHITE
            val dim = if (selected) c(0x99000000) else c(0xFF8A8A94)

            val idx = TextView(this@MainActivity).apply {
                text = String.format(Locale.US, "%02d", position + 1)
                setTextColor(dim)
                textSize = 12f
            }
            row.addView(idx, LinearLayout.LayoutParams(dp(30f), WC))

            val name = TextView(this@MainActivity).apply {
                text = ch.name
                setTextColor(fg)
                textSize = 15f
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(name, LinearLayout.LayoutParams(0, WC, 1f))

            val badgeText = StringBuilder()
            if (ch.urls.size > 1) badgeText.append("${ch.urls.size}源 ")
            if (ch.id == currentChannel?.id) badgeText.append("正在播放")
            if (badgeText.isNotEmpty()) {
                val badge = TextView(this@MainActivity).apply {
                    text = badgeText.toString().trim()
                    setTextColor(
                        when {
                            selected -> Color.BLACK
                            ch.id == currentChannel?.id -> c(0xFF64B5F6)
                            else -> dim
                        }
                    )
                    textSize = 11f
                }
                row.addView(
                    badge,
                    LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(6f) }
                )
            }
            row.layoutParams = AbsListView.LayoutParams(MP, WC)
            return row
        }
    }

    // ==================== 影视（TVBox / 影视仓 点播） ====================

    private val vodHasFocus: Boolean
        get() = ::vodPanel.isInitialized && vodPanel.visibility == View.VISIBLE &&
            (!::episodePanel.isInitialized || episodePanel.visibility != View.VISIBLE)

    private val vodSite: VodSite?
        get() = vodSites.getOrNull(vodSiteIndex)

    private fun showVodPanel() {
        Log.i("LiveTV", "showVodPanel sites=${vodSites.size} requested=$vodSitesRequested")
        if (loading || dialogShowing) return
        mainHandler.removeCallbacks(hideRunnable)
        if (vodSites.isEmpty()) {
            loadingOverlay.visibility = View.VISIBLE
            loadingText.text = "正在加载影视源…"
            openWhenReady = true
            prefetchVodSites()
            return
        }
        openVodPanel()
    }

    private fun openVodPanel() {
        if (vodSites.isEmpty()) return
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        mainHandler.removeCallbacks(hideRunnable)
        panelRoot.visibility = View.GONE
        hideError()
        vodPanel.visibility = View.VISIBLE
        if (vodSiteIndex !in vodSites.indices) vodSiteIndex = 0
        updateVodSiteLabel()
        if (vodItems.isEmpty()) {
            loadVodHome()
        } else {
            rebuildVodGroups()
            refreshVodAdapter()
            root.post { if (vodPanel.visibility == View.VISIBLE) vodList.requestFocus() }
        }
    }

    private fun hideVodPanel() {
        if (!::vodPanel.isInitialized) return
        detailRequestSeq++
        browsePrefs.edit().clear().apply()
        restorePage = null
        if (::previewPanel.isInitialized) previewPanel.visibility = View.GONE
        if (::episodePanel.isInitialized) episodePanel.visibility = View.GONE
        vodPanel.visibility = View.GONE
        if (playbackError != null) {
            root.post { btnRetry.requestFocus() }
        } else if (controlsVisible && currentChannel != null) {
            root.post { if (controlsVisible) btnPlay.requestFocus() }
        } else {
            root.requestFocus()
        }
    }

    private fun vodSubtitle(): String {
        val site = vodSite ?: return ""
        val cat = when {
            vodSearchKeyword.isNotEmpty() -> "搜索“$vodSearchKeyword”"
            vodSelectedClass.isEmpty() -> "最新"
            else -> vodClasses.firstOrNull { it.typeId == vodSelectedClass }?.typeName ?: ""
        }
        return "${site.name} · $cat · 第 $vodPage/$vodPageCount 页"
    }

    private fun updateVodPager() {
        if (!::tvVodPage.isInitialized) return
        tvVodPage.text = "第 $vodPage/$vodPageCount 页"
        val hasPrev = vodPage > 1
        val hasNext = vodPage < vodPageCount
        btnVodPrevPage.isEnabled = hasPrev
        btnVodPrevPage.alpha = if (hasPrev) 1f else 0.35f
        btnVodNextPage.isEnabled = hasNext
        btnVodNextPage.alpha = if (hasNext) 1f else 0.35f
    }

    private fun focusVodListIfNeeded() {
        root.post {
            if (vodPanel.visibility == View.VISIBLE && previewPanel.visibility != View.VISIBLE &&
                episodePanel.visibility != View.VISIBLE && webPanel.visibility != View.VISIBLE
            ) {
                val f = currentFocus
                if (f == null || f === root || f === vodList) vodList.requestFocus()
            }
        }
    }

    private fun applyVodHome(site: VodSite, home: VodHome, refreshSubtitleOnly: Boolean = false) {
        vodClasses = home.classes
        if (!refreshSubtitleOnly) {
            vodSelectedClass = ""
            if (pendingVoiceSearch.isEmpty()) vodSearchKeyword = ""
        }
        vodItems.clear()
        vodItems.addAll(home.items)
        vodPage = home.page.coerceAtLeast(1)
        vodPageCount = home.pageCount.coerceAtLeast(vodPage)
        rebuildVodGroups()
        refreshVodAdapter()
        tvVodSub.text = vodSubtitle()
        if (pendingVoiceSearch.isNotEmpty()) consumePendingVoiceSearch()
    }

    private val backupPool = Executors.newFixedThreadPool(3)
    private fun withBackups(sites: List<VodSite>): List<VodSite> {
        // 所有直连苹果 CMS 内置站点都参与备用池，主源失效/超时可尽快换到真正有片的源
        val extras = PlaylistRepository.BUILTIN_VOD_SOURCES
            .filter { VodUrlHelper.isVodApiUrl(it) }
            .filterNot { it.startsWith("https://360zy.com/") }
            .map { repo.vod.siteFromApiUrl(it, null) }
        val all = (sites + extras).distinctBy { it.api.trimEnd('/') }
        val first = all.firstOrNull { it.api == repo.lastVodSiteApi }
            ?: sites.firstOrNull { !it.api.startsWith("https://360zy.com/") } ?: all.firstOrNull() ?: return all
        val backups = backupSites(first, extras)
        return (listOf(first) + backups + sites).distinctBy { it.api.trimEnd('/') }
    }

    private fun alternate(primary: VodSite, choices: List<VodSite>, keyword: String = "", page: Int = 1): Pair<VodSite,VodHome>? {
        val queue = java.util.concurrent.ExecutorCompletionService<Pair<VodSite,VodHome>?>(backupPool)
        val candidates = backupSites(primary, choices)
        val tasks = candidates.map { site ->
            queue.submit(java.util.concurrent.Callable {
                runCatching {
                    val home = if (keyword.isBlank()) repo.vod.fetchHome(site)
                        else repo.vod.fetchSearch(site, keyword, page)
                    if (home.items.isEmpty()) null else site to home
                }.getOrNull()
            })
        }
        val until = android.os.SystemClock.elapsedRealtime() + 9500L
        try {
            repeat(tasks.size) {
                val result = queue.poll((until - android.os.SystemClock.elapsedRealtime()).coerceAtLeast(0),
                    java.util.concurrent.TimeUnit.MILLISECONDS) ?: return null
                result.get()?.let { return it }
            }
        } finally { tasks.forEach { it.cancel(true) } }
        return null
    }

    private fun activateBackup(site: VodSite) {
        val index = vodSites.indexOfFirst { it.api == site.api }
        if (index < 0) return
        vodSiteIndex = index
        repo.lastVodSiteApi = site.api
        updateVodSiteLabel()
        vodClasses = emptyList()
        vodSelectedClass = ""
        rebuildVodGroups()
        toast("已自动切换至 ${site.name}")
    }

    private fun loadVodHome(useCache: Boolean = true) {
        val site = vodSite ?: return
        if (vodLoading) return
        if (pendingVoiceSearch.isNotEmpty()) {
            consumePendingVoiceSearch()
            return
        }
        vodLoading = true
        val choices = vodSites
        tvVodSub.text = "正在加载《${site.name}》…"
        vodExecutor.execute {
            val cached = if (useCache) runCatching { repo.cachedVodHome(site) }.getOrNull() else null
            val primary = cached ?: runCatching { repo.vod.fetchHome(site) }.getOrNull()
            val backup = if (primary == null || primary.items.isEmpty() && primary.classes.isEmpty())
                alternate(site, choices) else null
            val home = backup?.second ?: primary
            val active = backup?.first ?: site
            mainHandler.post {
                if (isFinishing || isDestroyed || vodSite?.api != site.api) return@post
                vodLoading = false
                if (home == null) {
                    tvVodSub.text = "加载失败，请换源或刷新"
                    return@post
                }
                if (backup != null) activateBackup(active)
                applyVodHome(active, home)
                focusVodListIfNeeded()
                if (cached != null) refreshExecutor.execute {
                    runCatching { repo.saveVodHomeCache(site, repo.vod.fetchHome(site)) }
                }
            }
            if (home != null && cached == null) repo.saveVodHomeCache(active, home)
        }
    }

    private fun selectVodClass(typeId: String) {
        if (vodLoading) return
        vodSelectedClass = typeId
        vodSearchKeyword = ""
        rebuildVodGroups()
        loadVodList(typeId, 1, append = false)
    }

    private fun goVodPage(delta: Int) {
        if (vodLoading) return
        val target = (vodPage + delta).coerceIn(1, vodPageCount.coerceAtLeast(1))
        if (target == vodPage) return
        loadVodList(vodSelectedClass, target, append = false)
    }

    private fun loadVodList(typeId: String, page: Int, append: Boolean) {
        val site = vodSite ?: return
        if (vodLoading) return
        vodLoading = true
        val keyword = vodSearchKeyword
        val choices = vodSites
        tvVodSub.text = if (keyword.isNotEmpty()) "正在搜索“$keyword”…" else "${site.name} · 正在加载第 $page 页…"
        vodExecutor.execute {
            val primary = runCatching {
                if (keyword.isNotEmpty()) repo.vod.fetchSearch(site, keyword, page)
                else repo.vod.fetchList(site, typeId, page)
            }.getOrNull()
            val backup = if (typeId.isEmpty() && page == 1 &&
                (primary == null || keyword.isNotEmpty() && primary.items.isEmpty()))
                alternate(site, choices, keyword, page) else null
            val home = backup?.second ?: primary
            mainHandler.post {
                if (isFinishing || isDestroyed || vodSite?.api != site.api) return@post
                if (backup != null) activateBackup(backup.first)
                vodLoading = false
                if (home == null) {
                    tvVodSub.text = vodSubtitle()
                    toast(if (keyword.isNotEmpty()) "搜索失败，可换源再试" else "加载影片列表失败")
                    return@post
                }
                vodItems.clear()
                vodItems.addAll(home.items)
                vodList.setSelection(0)
                if (home.page > 0) vodPage = page
                vodPageCount = home.pageCount.coerceAtLeast(page).coerceAtLeast(1)
                refreshVodAdapter()
                tvVodSub.text = vodSubtitle()
                if (home.items.isEmpty()) toast(if (keyword.isNotEmpty()) "没有搜索到“$keyword”" else "这一页没有内容")
                if (pendingVoiceSearch.isNotEmpty()) consumePendingVoiceSearch()
            }
        }
    }

    private fun rebuildVodGroups() {
        if (!::vodGroupContainer.isInitialized) return
        vodGroupContainer.removeAllViews()
        val entries = ArrayList<Pair<String, String>>()
        entries.add("" to "最新")
        for (c in vodClasses) entries.add(c.typeId to c.typeName)
        for ((id, name) in entries) {
            val b = makeButton(name, compact = true)
            b.setBackgroundResource(
                if (id == vodSelectedClass) R.drawable.btn_bg_selected else R.drawable.btn_bg
            )
            b.setOnClickListener { selectVodClass(id) }
            if (::vodList.isInitialized) b.nextFocusDownId = vodList.id
            vodGroupContainer.addView(
                b,
                LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(6f) }
            )
        }
    }

    private fun highlightVod(next: Int) {
        val old = vodAdapter.selectedPos
        vodAdapter.selectedPos = next
        for (index in intArrayOf(old, next)) {
            if (index < 0) continue
            val row = vodList.getChildAt(index / VOD_COLS - vodList.firstVisiblePosition) as? LinearLayout ?: continue
            val cell = row.getChildAt(index % VOD_COLS) as? LinearLayout ?: continue
            val active = index == next
            (cell.background as? GradientDrawable)?.apply {
                setColor(if (active) c(0xFF34301F) else Color.TRANSPARENT)
                setStroke(if (active) dp(2f) else 0, c(0xFFFFC107))
            }
            (cell.getChildAt(1) as? TextView)?.apply {
                setTextColor(if (active) c(0xFFFFC107) else Color.WHITE)
                setTypeface(Typeface.DEFAULT, if (active) Typeface.BOLD else Typeface.NORMAL)
            }
        }
    }

    private fun refreshVodAdapter() {
        if (!::vodAdapter.isInitialized) return
        val site = vodSite ?: return
        artJob?.cancel(true)
        val page = vodItems.map { item ->
            if (item.pic.isBlank()) item.copy(pic = postersById.get(site.api + "|" + item.id).orEmpty()) else item
        }
        vodAdapter.items = page
        val missing = page.filter { it.pic.isBlank() }.map { it.id }.distinct()
        if (missing.isNotEmpty()) artJob = artExecutor.submit {
            val found = mutableMapOf<String, String>()
            for (ids in missing.chunked(20)) {
                if (Thread.currentThread().isInterrupted) return@submit
                runCatching { found.putAll(repo.vod.posters(site, ids)) }
            }
            mainHandler.post {
                if (isDestroyed || vodAdapter.items !== page || site.api != vodSite?.api || found.isEmpty()) return@post
                found.forEach { (id, url) -> postersById.put(site.api + "|" + id, url) }
                vodAdapter.items = page.map { item -> found[item.id]?.let { item.copy(pic = it) } ?: item }
                vodAdapter.notifyDataSetChanged()
            }
        }
        vodAdapter.selectedPos = if (vodItems.isEmpty()) -1 else 0
        vodAdapter.notifyDataSetChanged()
        if (restoreIndex >= 0 && page.isNotEmpty()) {
            val pos = restoreIndex.coerceIn(0, page.lastIndex)
            restoreIndex = -1
            vodAdapter.selectedPos = pos
            vodList.post {
                if (!isDestroyed && vodPanel.visibility == View.VISIBLE) {
                    vodList.requestFocus()
                    vodList.setSelection(pos / VOD_COLS)
                    highlightVod(pos)
                }
            }
        }
        updateVodPager()
    }

    // ===== 影视网格（每行 5 个海报）遥控器导航：不依赖 ListView 默认焦点，方向键与确定键自己处理 =====
    private fun moveVodSelection(delta: Int, vertical: Boolean) {
        val items = vodAdapter.items
        if (items.isEmpty()) return
        val cur = if (vodAdapter.selectedPos in items.indices) vodAdapter.selectedPos else 0
        val last = items.lastIndex
        val next: Int
        if (vertical) {
            if (delta < 0) {
                if (cur < VOD_COLS) {
                    if (vodGroupContainer.childCount > 0) vodGroupContainer.getChildAt(0).requestFocus()
                    return
                }
                next = cur - VOD_COLS
            } else {
                val down = cur + VOD_COLS
                if (down > last) {
                    if (btnVodNextPage.isEnabled) {
                        btnVodNextPage.requestFocus()
                        return
                    }
                    next = cur
                } else {
                    next = down
                }
            }
        } else {
            val col = cur % VOD_COLS
            if (delta < 0 && col == 0) return
            if (delta > 0 && col == VOD_COLS - 1) return
            next = cur + delta
            if (next < 0 || next > last) return
        }
        highlightVod(next)
        if (next / VOD_COLS != cur / VOD_COLS) vodList.setSelection(next / VOD_COLS)
        if (currentFocus !== vodList) vodList.requestFocus()
    }

    private fun activateSelectedVodItem() {
        val items = vodAdapter.items
        if (items.isEmpty()) return
        val pos = vodAdapter.selectedPos.takeIf { it in items.indices } ?: 0
        openVodDetail(items[pos])
    }

    private fun showVodSearchDialog() {
        if (dialogShowing) return
        mainHandler.removeCallbacks(hideRunnable)
        val edit = EditText(this).apply {
            hint = "输入片名，例如：庆余年"
            setText(vodSearchKeyword)
            setSelection(text.length)
            setTextColor(Color.WHITE)
            setHintTextColor(c(0xFF77777F))
            textSize = 16f
            isSingleLine = true
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            setPadding(dp(12f), dp(10f), dp(12f), dp(10f))
        }
        val wrap = FrameLayout(this).apply {
            setPadding(dp(20f), dp(10f), dp(20f), 0)
            addView(edit, FrameLayout.LayoutParams(MP, WC))
        }
        val dlg = AlertDialog.Builder(this)
            .setTitle("搜索影片（当前源：${vodSite?.name ?: ""}）")
            .setView(wrap)
            .setPositiveButton("搜索") { _, _ ->
                val kw = edit.text.toString().trim()
                if (kw.isEmpty()) {
                    toast("请输入片名")
                } else {
                    vodSearchKeyword = kw
                    vodSelectedClass = ""
                    rebuildVodGroups()
                    loadVodList("", 1, append = false)
                }
            }
            .setNeutralButton("清除搜索") { _, _ ->
                if (vodSearchKeyword.isNotEmpty()) {
                    vodSearchKeyword = ""
                    loadVodList(vodSelectedClass, 1, append = false)
                }
            }
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener {
            dialogShowing = true
            edit.requestFocus()
        }
        dlg.setOnDismissListener {
            dialogShowing = false
            if (vodPanel.visibility == View.VISIBLE) focusVodListIfNeeded()
        }
        dlg.show()
        dlg.window?.decorView?.let { Lang.attach(it) }
    }

    private fun showVodPlatformDialog() {
        if (dialogShowing) return
        val items = arrayOf("哔哩哔哩（官方网页版）", "优酷（官方网页版）")
        val dlg = AlertDialog.Builder(this)
            .setTitle("内置平台入口（网页版，会员请登录官方账号）")
            .setItems(items) { _, which ->
                if (which == 0) openWebPanel("哔哩哔哩", "https://m.bilibili.com/")
                else openWebPanel("优酷", "https://m.youku.com/")
            }
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener { dialogShowing = true }
        dlg.setOnDismissListener { dialogShowing = false }
        dlg.show()
        dlg.window?.decorView?.let { Lang.attach(it) }
    }

    private fun openWebPanel(title: String, url: String) {
        if (webPanel.parent == null) {
            try {
                buildWebPanel()
                voicePanel.bringToFront()
            } catch (failure: Throwable) {
                Log.w("LiveTV", "WebView initialization failed", failure)
                toast("系统网页组件不可用，请使用影视或直播")
                return
            }
        }
        webReturnToVod = vodPanel.visibility == View.VISIBLE
        tvWebTitle.text = title
        panelRoot.visibility = View.GONE
        controlsVisible = false
        controlsOverlay.visibility = View.GONE
        previewPanel.visibility = View.GONE
        episodePanel.visibility = View.GONE
        vodPanel.visibility = View.GONE
        webPanel.visibility = View.VISIBLE
        webView.loadUrl(url)
        root.post { webView.requestFocus() }
    }

    private fun hideWebPanel() {
        if (!::webPanel.isInitialized || webPanel.visibility != View.VISIBLE) return
        if (webCustomView != null) {
            webPanel.removeView(webCustomView)
            webCustomView = null
        }
        webPanel.visibility = View.GONE
        webView.stopLoading()
        if (webReturnToVod) {
            webReturnToVod = false
            vodPanel.visibility = View.VISIBLE
            root.post { vodList.requestFocus() }
            return
        }
        if (vodPanel.visibility == View.VISIBLE) {
            root.post { vodList.requestFocus() }
        } else if (controlsVisible && currentChannel != null) {
            root.post { if (controlsVisible) btnPlay.requestFocus() }
        } else {
            root.requestFocus()
        }
    }

    private fun moveEpisodeSelection(delta: Int) {
        val items = episodeAdapter.items
        if (items.isEmpty()) return
        val cur = if (episodeAdapter.selectedPos in items.indices) episodeAdapter.selectedPos else 0
        if (delta < 0 && cur == 0 && episodeLineContainer.childCount > 0) {
            // 到顶再按上：跳到线路按钮
            episodeLineContainer.getChildAt(0).requestFocus()
            return
        }
        val next = (cur + delta).coerceIn(0, items.lastIndex)
        if (next != episodeAdapter.selectedPos) {
            episodeAdapter.selectedPos = next
            episodeAdapter.notifyDataSetChanged()
        }
        episodeList.setSelection(next)
        if (currentFocus !== episodeList) episodeList.requestFocus()
    }

    private fun activateSelectedEpisode() {
        val items = episodeAdapter.items
        if (items.isEmpty()) return
        val pos = episodeAdapter.selectedPos.takeIf { it in items.indices } ?: 0
        startVodEpisodeAt(pos)
    }

    private fun startVodEpisodeAt(position: Int) {
        val ep = episodeAdapter.items.getOrNull(position) ?: return
        val detail = vodDetail ?: return
        if (detail.lines.isEmpty()) return
        Log.i("LiveTV", "episodeClick pos=$position name=${ep.name} url=${ep.url} lines=${detail.lines.size} line=$vodLineIndex")
        val pb = VodPlayback(
            title = detail.name,
            detail = detail,
            lineIndex = vodLineIndex.coerceIn(0, detail.lines.lastIndex),
            epIndex = position
        )
        playVodEpisode(pb)
        hideEpisodePanel()
        hideVodPanel()
    }

    private fun showVodSiteDialog() {
        if (vodSites.isEmpty()) {
            showVodPanel()
            return
        }
        if (dialogShowing) return
        val standby = vodSite?.let { backupSites(it, vodSites) }.orEmpty()
        val names = vodSites.mapIndexed { i, s ->
            (if (i == vodSiteIndex) "当前  " else if (s in standby) "备用  " else "   ") + "${i + 1}. ${s.name}"
        }.toTypedArray()
        val dlg = AlertDialog.Builder(this)
            .setTitle("切换影视源（共 ${vodSites.size} 个，选中后原地刷新）")
            .setItems(names) { _, which ->
                if (which != vodSiteIndex) {
                    switchVodSiteInPlace(which)
                } else {
                    vodPanel.visibility = View.VISIBLE
                    root.post { vodList.requestFocus() }
                }
            }
            .setNegativeButton("取消") { _, _ ->
                vodPanel.visibility = View.VISIBLE
                root.post { vodList.requestFocus() }
            }
            .create()
        dlg.setOnShowListener { dialogShowing = true }
        dlg.setOnDismissListener {
            dialogShowing = false
            if (vodPanel.visibility != View.VISIBLE && episodePanel.visibility != View.VISIBLE &&
                channels.isNotEmpty() && currentChannel != null && playbackError == null
            ) {
                // 用户直接取消了整轮操作时，回到播放画面
                if (!vodPanelPendingShow) root.requestFocus()
            }
            vodPanelPendingShow = false
        }
        vodPanelPendingShow = true
        dlg.show()
        dlg.window?.decorView?.let { Lang.attach(it) }
    }

    private fun updateVodSiteLabel() {
        if (!::btnVodSite.isInitialized) return
        btnVodSite.text = if (vodSites.isEmpty()) "换源" else "换源 ${vodSiteIndex + 1}/${vodSites.size}"
    }

    /** 像直播“换源”一样：点一下直接切换下一个影视源，长按才弹出源列表挑选 */
    private fun switchVodSiteRelative(delta: Int) {
        if (vodSites.size < 2 || dialogShowing) return
        val size = vodSites.size
        val next = ((vodSiteIndex + delta) % size + size) % size
        switchVodSiteInPlace(next)
    }

    private var detailRequestSeq = 0
    private val fastSourcePool = Executors.newFixedThreadPool(4)

    /** 在影视面板内原地切换源：保留当前分类/搜索/页码，旧列表留在画面上直到新源数据返回，不重建整页 */
    private fun switchVodSiteInPlace(which: Int) {
        val target = vodSites.getOrNull(which) ?: return
        if (which == vodSiteIndex) {
            vodPanel.visibility = View.VISIBLE
            updateVodSiteLabel()
            root.post { vodList.requestFocus() }
            return
        }
        val keepKeyword = vodSearchKeyword
        val keepPage = vodPage
        val keepClassName = vodClasses.firstOrNull { it.typeId == vodSelectedClass }?.typeName ?: ""
        val choices = vodSites
        detailRequestSeq++
        vodLoading = true
        vodSiteIndex = which
        repo.lastVodSiteApi = target.api
        updateVodSiteLabel()
        vodPanel.visibility = View.VISIBLE
        // 不清空 vodClasses/vodItems，旧画面保留，避免白屏和整体界面跳变
        tvVodSub.text = "正在切换到《${target.name}》…"
        TuneLog.log("vodSwapStart target=${target.name}")
        vodExecutor.execute {
            val primary = runCatching {
                if (keepKeyword.isNotBlank()) repo.vod.fetchSearch(target, keepKeyword, keepPage)
                else repo.vod.fetchHome(target)
            }.getOrNull()
            var active = target
            var home = primary
            if (home == null || home.items.isEmpty() && home.classes.isEmpty()) {
                val alt = alternate(target, choices, keepKeyword, keepPage)
                if (alt != null) { active = alt.first; home = alt.second }
            }
            // 原来源浏览的是某个分类时，在新源里找同名分类并保持当前页码
            var mappedClass: String? = null
            if (home != null && keepKeyword.isBlank() && keepClassName.isNotEmpty()) {
                val match = home.classes.firstOrNull { it.typeName == keepClassName }
                    ?: home.classes.firstOrNull { it.typeName.isNotEmpty() && (it.typeName.contains(keepClassName) || keepClassName.contains(it.typeName)) }
                if (match != null && match.typeId.isNotEmpty()) {
                    mappedClass = match.typeId
                    val pageData = runCatching { repo.vod.fetchList(active, match.typeId, keepPage) }.getOrNull()
                    if (pageData != null && pageData.items.isNotEmpty()) home = pageData
                }
            }
            mainHandler.post {
                if (isFinishing || isDestroyed || vodSite?.api != target.api) return@post
                vodLoading = false
                vodPanel.visibility = View.VISIBLE
                if (home == null) {
                    tvVodSub.text = vodSubtitle()
                    TuneLog.log("vodSwapFail target=${target.name}")
                    toast("《${target.name}》加载失败，可再换一个源")
                    root.post { if (vodPanel.visibility == View.VISIBLE) vodList.requestFocus() }
                    return@post
                }
                if (active.api != target.api) {
                    val idx = vodSites.indexOfFirst { it.api == active.api }
                    if (idx >= 0) vodSiteIndex = idx
                    repo.lastVodSiteApi = active.api
                    updateVodSiteLabel()
                    toast("已自动切换至 ${active.name}")
                } else {
                    toast("已切换到 ${active.name}")
                }
                vodClasses = home.classes
                vodSearchKeyword = keepKeyword
                vodSelectedClass = if (keepKeyword.isBlank() && mappedClass != null &&
                    home.classes.any { it.typeId == mappedClass }) mappedClass!! else ""
                vodItems.clear()
                vodItems.addAll(home.items)
                vodPage = if (keepKeyword.isNotBlank()) keepPage.coerceAtLeast(1) else home.page.coerceAtLeast(1)
                vodPageCount = home.pageCount.coerceAtLeast(vodPage).coerceAtLeast(1)
                rebuildVodGroups()
                refreshVodAdapter()
                tvVodSub.text = vodSubtitle()
                TuneLog.log("vodSwapDone site=${active.name} api=${active.api} items=${home.items.size}")
                vodList.requestFocus()
            }
        }
    }

    private var vodPanelPendingShow: Boolean = false

    private fun openVodDetail(item: VodItem) {
        val site = vodSite ?: return
        if (vodLoading) return
        val seq = ++detailRequestSeq
        vodLoading = true
        Log.i("LiveTV", "openVodDetail id=${item.id} name=${item.name} site=${site.name}")
        TuneLog.log("openVodDetail name=${item.name} site=${site.name}")
        tvVodSub.text = "正在为《${item.name}》挑选最快的源…"
        val choices = vodSites
        vodExecutor.execute {
            val startAt = android.os.SystemClock.elapsedRealtime()
            // 候选池：当前源 + 最多 3 个直连内置备用站，避免老盒子网络被同时请求挤爆
            val pool = ArrayList<VodSite>()
            for (u in PlaylistRepository.BUILTIN_VOD_SOURCES) {
                if (VodUrlHelper.isVodApiUrl(u) && !u.startsWith("https://360zy.com/")) {
                    pool.add(repo.vod.siteFromApiUrl(u, null))
                }
            }
            pool.addAll(choices)
            val candidates = ArrayList<VodSite>(4)
            candidates.add(site)
            for (s in backupSites(site, pool.distinctBy { it.api.trimEnd('/') })) {
                if (candidates.size >= TuningConfig.FAST_SOURCE_CANDIDATES) break
                if (candidates.none { it.api.trimEnd('/') == s.api.trimEnd('/') }) candidates.add(s)
            }
            // 当前源直接取详情；其他源按片名搜索再取详情。谁先返回可用线路就选谁（按实测响应速度）
            val queue = java.util.concurrent.ExecutorCompletionService<Pair<VodSite, VodDetail>?>(fastSourcePool)
            val tasks = candidates.map { s ->
                queue.submit(java.util.concurrent.Callable {
                    val t0 = android.os.SystemClock.elapsedRealtime()
                    val res = runCatching {
                        if (s.api.trimEnd('/') == site.api.trimEnd('/')) {
                            repo.vod.fetchDetail(s, item.id)?.let { if (it.lines.isNotEmpty()) s to it else null }
                        } else {
                            val found = repo.vod.fetchSearch(s, item.name, 1)
                            val want = item.name.trim()
                            val target = found.items.firstOrNull { it.name.trim() == want }
                                ?: found.items.firstOrNull {
                                    it.name.isNotBlank() && (it.name.contains(want) || want.contains(it.name.trim()))
                                } ?: return@runCatching null
                            repo.vod.fetchDetail(s, target.id)?.let { if (it.lines.isNotEmpty()) s to it else null }
                        }
                    }.getOrNull()
                    Log.i("LiveTV", "fastSource try ${s.name} ok=${res != null} ms=${android.os.SystemClock.elapsedRealtime() - t0}")
                    res
                })
            }
            var winner: Pair<VodSite, VodDetail>? = null
            var remaining = tasks.size
            val deadline = startAt + TuningConfig.FAST_SOURCE_DEADLINE_MS
            while (remaining > 0) {
                val left = deadline - android.os.SystemClock.elapsedRealtime()
                if (left <= 0) break
                val fut = try {
                    queue.poll(left, java.util.concurrent.TimeUnit.MILLISECONDS)
                } catch (_: InterruptedException) {
                    null
                } ?: break
                remaining--
                val res = runCatching { fut.get() }.getOrNull() ?: continue
                val nm = res.second.name.trim()
                val want = item.name.trim()
                if (nm == want || nm.contains(want) || want.contains(nm)) {
                    winner = res
                    break
                }
            }
            tasks.forEach { runCatching { it.cancel(true) } }
            val elapsed = android.os.SystemClock.elapsedRealtime() - startAt
            Log.i("LiveTV", "fastSource winner=${winner?.first?.name} ms=$elapsed tried=${candidates.size}")
            TuneLog.log("fastSource winner=${winner?.first?.name} ms=$elapsed tried=${candidates.size}")
            mainHandler.post {
                if (seq != detailRequestSeq || isFinishing || isDestroyed || vodPanel.visibility != View.VISIBLE) return@post
                vodLoading = false
                if (vodPanel.visibility == View.VISIBLE) tvVodSub.text = vodSubtitle()
                val win = winner
                if (win == null) {
                    toast("《${item.name}》暂时没有可播放的源")
                    return@post
                }
                detailOrigin = win.first
                toast("${if (win.first.api.trimEnd('/') == site.api.trimEnd('/')) "最快源" else "已自动选择最快源"}：${win.first.name}（${elapsed}ms）")
                showPreviewPanel(win.second, item)
            }
        }
    }

    // ---------- 预览（详情）界面：大海报 + 元信息 + 简介 + 播放/选集 ----------
    private fun showPreviewPanel(detail: VodDetail, item: VodItem) {
        if (!::previewPanel.isInitialized) return
        Log.i("LiveTV", "showPreviewPanel ${detail.name} lines=${detail.lines.size}")
        TuneLog.log("showPreviewPanel ${detail.name} lines=${detail.lines.size}")
        vodDetail = detail
        var lineIdx = 0
        val pb = vodPlayback
        if (pb != null && pb.title == detail.name) {
            lineIdx = pb.lineIndex.coerceIn(0, detail.lines.lastIndex)
            vodLineIndex = lineIdx
        }
        val poster = detail.pic.ifEmpty { item.pic }
        posterLoader.load(poster, ivPreviewPoster, dp(290f), dp(430f), detailOrigin?.api ?: vodSite?.api)
        tvPreviewTitle.text = detail.name
        val meta = listOf(detail.typeName.ifEmpty { item.typeName }, detail.remarks.ifEmpty { item.remarks }, detail.year, detail.area,
            detailOrigin?.name?.let { "源：$it" } ?: "")
            .filter { it.isNotEmpty() }.distinct().joinToString(" · ")
        tvPreviewMeta.text = meta.ifEmpty { "影视详情" }
        tvPreviewMeta.visibility = if (meta.isEmpty()) View.GONE else View.VISIBLE
        tvPreviewDesc.text = detail.content.ifEmpty { "暂无简介，可直接播放或进入选集查看线路。" }
        val epCount = detail.lines.getOrNull(lineIdx)?.episodes?.size ?: 0
        btnPreviewEpisode.text = if (epCount > 0) "选集（${epCount}集）" else "选集"
        previewPanel.visibility = View.VISIBLE
        root.post { if (previewPanel.visibility == View.VISIBLE) btnPreviewPlay.requestFocus() }
    }

    private fun hidePreviewPanel(restoreFocus: Boolean = true) {
        if (!::previewPanel.isInitialized) return
        previewPanel.visibility = View.GONE
        if (restoreFocus && vodPanel.visibility == View.VISIBLE) {
            root.post { if (vodPanel.visibility == View.VISIBLE && episodePanel.visibility != View.VISIBLE) vodList.requestFocus() }
        }
    }

    private fun startFirstEpisode() {
        val detail = vodDetail ?: return
        val line = detail.lines.getOrNull(vodLineIndex.coerceIn(0, detail.lines.lastIndex)) ?: return
        if (line.episodes.isEmpty()) {
            toast("该线路没有可播放的剧集")
            return
        }
        val pb = VodPlayback(
            title = detail.name,
            detail = detail,
            lineIndex = vodLineIndex.coerceIn(0, detail.lines.lastIndex),
            epIndex = 0
        )
        playVodEpisode(pb)
        hidePreviewPanel(restoreFocus = false)
        hideEpisodePanel()
        hideVodPanel()
    }

    private fun showEpisodePanel(detail: VodDetail) {
        Log.i("LiveTV", "showEpisodePanel ${detail.name} lines=${detail.lines.size}")
        vodDetail = detail
        if (vodPlayback?.detail === detail) detailOrigin = vodPlayback?.origin
        vodLineIndex = 0
        val pb = vodPlayback
        if (pb != null && pb.title == detail.name) {
            vodLineIndex = pb.lineIndex.coerceIn(0, detail.lines.lastIndex)
        }
        tvEpisodeTitle.text = detail.name
        rebuildEpisodeLines()
        rebuildEpisodeList()
        episodePanel.visibility = View.VISIBLE
        episodeList.requestFocus()
        root.post {
            if (episodePanel.visibility == View.VISIBLE) {
                episodeList.requestFocus()
                episodeList.setSelection(episodeAdapter.selectedPos.coerceAtLeast(0))
            }
        }
    }

    private fun hideEpisodePanel() {
        if (!::episodePanel.isInitialized) return
        episodePanel.visibility = View.GONE
        when {
            playbackError != null -> root.post { btnRetry.requestFocus() }
            vodPanel.visibility == View.VISIBLE -> root.post { vodList.requestFocus() }
            controlsVisible && currentChannel != null -> root.post { if (controlsVisible) btnPlay.requestFocus() }
            else -> root.requestFocus()
        }
    }

    private fun rebuildEpisodeLines() {
        if (!::episodeLineContainer.isInitialized) return
        episodeLineContainer.removeAllViews()
        val detail = vodDetail ?: return
        for ((idx, line) in detail.lines.withIndex()) {
            val b = makeButton("${line.name}（${line.episodes.size}集）", compact = true)
            b.setBackgroundResource(
                if (idx == vodLineIndex) R.drawable.btn_bg_selected else R.drawable.btn_bg
            )
            b.setOnClickListener {
                vodLineIndex = idx
                rebuildEpisodeLines()
                rebuildEpisodeList()
                root.post { episodeList.requestFocus() }
            }
            if (::episodeList.isInitialized) b.nextFocusDownId = episodeList.id
            episodeLineContainer.addView(
                b,
                LinearLayout.LayoutParams(WC, WC).apply { rightMargin = dp(6f) }
            )
        }
    }

    private fun rebuildEpisodeList() {
        if (!::episodeAdapter.isInitialized) return
        val detail = vodDetail ?: return
        val line = detail.lines.getOrNull(vodLineIndex) ?: return
        episodeAdapter.items = line.episodes
        val pb = vodPlayback
        episodeAdapter.selectedPos = if (pb != null && pb.title == detail.name && pb.lineIndex == vodLineIndex) pb.epIndex else 0
        episodeAdapter.notifyDataSetChanged()
    }

    private val browsePrefs by lazy { getSharedPreferences("browse_resume", MODE_PRIVATE) }
    private var restorePage: Map<String, *>? = null
    private var restoreIndex = -1
    private fun savePage() {
        if (vodPanel.visibility != View.VISIBLE || vodLoading || vodItems.isEmpty() || restorePage != null) return
        val site = vodSite ?: return
        browsePrefs.edit().putString("api", site.api).putString("keyword", vodSearchKeyword)
            .putString("type", vodSelectedClass).putInt("page", vodPage)
            .putInt("index", vodAdapter.selectedPos).apply()
    }

    private fun resumePageIfReady() {
        val state = restorePage ?: return
        if (loading || vodSitesRequested || vodSites.isEmpty()) return
        restorePage = null
        val idx = vodSites.indexOfFirst { it.api == state["api"] }
        if (idx < 0 || isDestroyed || isFinishing || vodPanel.visibility == View.VISIBLE) return
        vodSiteIndex = idx
        restoreIndex = state["index"] as? Int ?: 0
        val page = state["page"] as? Int ?: 1
        vodSearchKeyword = state["keyword"] as? String ?: ""
        vodSelectedClass = state["type"] as? String ?: ""
        hideControls()
        vodPanel.visibility = View.VISIBLE
        if (page == 1 && vodSearchKeyword.isEmpty() && vodSelectedClass.isEmpty()) loadVodHome()
        else {
            rebuildVodGroups()
            loadVodList(vodSelectedClass, page, false)
        }
    }

    private val resumePrefs by lazy { getSharedPreferences("movie_resume", MODE_PRIVATE) }
    private var resumeMs = 0L
    private var restoring = false
    private var lineAttempts = 0
    private var detailOrigin: VodSite? = null
    private val checkpoint = object : Runnable {
        override fun run() {
            savePage()
            if (player.isPlaying && vodPlayback != null) {
                restoring = false
                saveMovie()
            }
            mainHandler.postDelayed(this, 5000)
        }
    }

    private fun saveMovie() {
        val pb = vodPlayback ?: return
        val site = pb.origin ?: return
        if (restoring || player.playbackState == Player.STATE_ENDED) return
        resumePrefs.edit().putString("api", site.api).putInt("type", site.type)
            .putString("id", pb.detail.id).putString("name", pb.title)
            .putInt("line", pb.lineIndex).putInt("ep", pb.epIndex)
            .putLong("pos", player.currentPosition.coerceAtLeast(0)).apply()
    }

    private fun restoreMovie() {
        val prefs = resumePrefs
        val api = prefs.getString("api", null) ?: return
        val id = prefs.getString("id", null) ?: return
        val name = prefs.getString("name", null)
        val line = prefs.getInt("line", 0)
        val ep = prefs.getInt("ep", 0)
        val pos = prefs.getLong("pos", 0)
        val site = repo.vod.siteFromApiUrl(api, null).copy(type = prefs.getInt("type", 1))
        prefs.edit().clear().apply()
        restoring = true
        vodExecutor.execute {
            val detail = runCatching { repo.vod.fetchDetail(site, id) }.getOrNull()
            mainHandler.post {
                if (!restoring || isFinishing || isDestroyed) return@post
                if (detail == null || detail.name != name ||
                    detail.lines.getOrNull(line)?.episodes?.getOrNull(ep) == null) {
                    restoring = false
                    toast("上次影片暂时无法恢复")
                    return@post
                }
                resumeMs = pos
                playVodEpisode(VodPlayback(detail.name, detail, line, ep, site))
                toast("已恢复《$name》第${ep+1}集")
            }
        }
    }

    private fun retryMovieLine(manual: Boolean = false): Boolean {
        val pb = vodPlayback ?: return false
        if (manual) lineAttempts = 0
        val retryBase = lineAttempts
        while (lineAttempts < minOf(TuningConfig.LINE_RETRY_MAX, pb.detail.lines.size - 1)) {
            val idx = (pb.lineIndex + 1 + lineAttempts - retryBase) % pb.detail.lines.size
            lineAttempts++
            val next = pb.detail.lines[idx].episodes.getOrNull(pb.epIndex) ?: continue
            if (next.url == pb.line.episodes[pb.epIndex].url) continue
            resumeMs = player.currentPosition.coerceAtLeast(0)
            Log.i("LiveTV", "retryMovieLine switch ${pb.lineIndex}->$idx/${pb.detail.lines.size} line=${pb.detail.lines[idx].name} manual=$manual attempt=$lineAttempts")
            TuneLog.log("retryMovieLine switch ${pb.lineIndex}->$idx/${pb.detail.lines.size} line=${pb.detail.lines[idx].name} manual=$manual attempt=$lineAttempts")
            toast("切换至 ${pb.detail.lines[idx].name}")
            playVodEpisode(pb.copy(lineIndex = idx), true)
            return true
        }
        Log.i("LiveTV", "retryMovieLine exhausted lines=${pb.detail.lines.size} attempts=$lineAttempts")
        TuneLog.log("retryMovieLine exhausted lines=${pb.detail.lines.size} attempts=$lineAttempts manual=$manual")
        if (manual) toast("没有其他可用线路")
        return false
    }

    private fun playVodEpisode(pb: VodPlayback, retrying: Boolean = false) {
        val ep = pb.line.episodes.getOrNull(pb.epIndex) ?: return
        Log.i("LiveTV", "playVodEpisode ${pb.title} ep=${pb.epIndex} url=${ep.url}")
        TuneLog.log("playVodEpisode ${pb.title} ep=${pb.epIndex} line=${pb.line.name} url=${ep.url}")
        if (!retrying) lineAttempts = 0
        vodPlayback = pb.copy(origin = pb.origin ?: detailOrigin ?: vodSite)
        val ch = Channel(
            id = "vod-${pb.title.hashCode()}-${pb.lineIndex}-${pb.epIndex}",
            name = pb.title,
            group = "影视 · ${pb.line.name}",
            logo = null,
            urls = listOf(ep.url)
        )
        startPlayback(ch, 0)
        saveMovie()
    }

    private fun switchVodEpisode(delta: Int) {
        val pb = vodPlayback ?: return
        val eps = pb.line.episodes
        if (eps.isEmpty()) return
        val next = (pb.epIndex + delta + eps.size) % eps.size
        playVodEpisode(pb.copy(epIndex = next))
        toast("第 ${next + 1}/${eps.size} 集")
    }

    private fun onPlaybackEnded() {
        val pb = vodPlayback ?: return
        val eps = pb.line.episodes
        if (pb.epIndex + 1 < eps.size) {
            playVodEpisode(pb.copy(epIndex = pb.epIndex + 1))
        } else {
            resumePrefs.edit().clear().apply()
            toast("已播放完最后一集")
        }
    }

    /** 海报网格适配器：ListView 每一行放 VOD_COLS 个海报卡片（一页 20 部影片） */
    private inner class VodAdapter : BaseAdapter() {
        var items: List<VodItem> = emptyList()
        var selectedPos: Int = -1

        override fun getCount(): Int = (items.size + VOD_COLS - 1) / VOD_COLS

        override fun getItem(position: Int): Any = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.TOP
            row.setPadding(dp(8f), dp(3f), dp(8f), dp(3f))
            for (col in 0 until VOD_COLS) {
                val idx = position * VOD_COLS + col
                if (idx > items.lastIndex) {
                    row.addView(View(this@MainActivity), LinearLayout.LayoutParams(0, WC, 1f))
                    continue
                }
                val item = items[idx]
                val selected = idx == selectedPos
                val cell = LinearLayout(this@MainActivity).apply {
                    orientation = LinearLayout.VERTICAL
                    setPadding(dp(4f), dp(4f), dp(4f), dp(4f))
                    background = GradientDrawable().apply {
                        cornerRadius = dp(6f).toFloat()
                        setColor(if (selected) c(0xFF34301F) else Color.TRANSPARENT)
                        if (selected) setStroke(dp(2f), c(0xFFFFC107))
                    }
                }
                val poster = ImageView(this@MainActivity).apply {
                    scaleType = ImageView.ScaleType.CENTER_CROP
                    setBackgroundColor(c(0xFF1E1E26))
                }
                cell.addView(poster, LinearLayout.LayoutParams(MP, dp(126f)))
                posterLoader.load(item.pic, poster, dp(160f), dp(140f), vodSite?.api)

                val name = TextView(this@MainActivity).apply {
                    text = item.name
                    setTextColor(if (selected) c(0xFFFFC107) else Color.WHITE)
                    textSize = 13f
                    setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                    isSingleLine = true
                    ellipsize = TextUtils.TruncateAt.END
                    gravity = Gravity.CENTER_HORIZONTAL
                    setPadding(0, dp(4f), 0, 0)
                }
                cell.addView(name, LinearLayout.LayoutParams(MP, WC))

                val note = item.remarks.ifEmpty { item.typeName }
                if (note.isNotEmpty()) {
                    cell.addView(TextView(this@MainActivity).apply {
                        text = note
                        setTextColor(if (selected) c(0xFFD6B656) else c(0xFF8A8A94))
                        textSize = 11f
                        isSingleLine = true
                        ellipsize = TextUtils.TruncateAt.END
                        gravity = Gravity.CENTER_HORIZONTAL
                    }, LinearLayout.LayoutParams(MP, WC))
                }
                row.addView(cell, LinearLayout.LayoutParams(0, WC, 1f).apply {
                    leftMargin = dp(3f)
                    rightMargin = dp(3f)
                })
            }
            row.layoutParams = AbsListView.LayoutParams(MP, WC)
            return row
        }
    }

    private inner class EpisodeAdapter : BaseAdapter() {
        var items: List<VodEpisode> = emptyList()
        var selectedPos: Int = -1

        override fun getCount(): Int = items.size

        override fun getItem(position: Int): Any = items[position]

        override fun getItemId(position: Int): Long = position.toLong()

        override fun getView(position: Int, convertView: View?, parent: ViewGroup?): View {
            val ep = items[position]
            val selected = position == selectedPos
            val pb = vodPlayback
            val playing = pb != null && pb.title == vodDetail?.name &&
                pb.lineIndex == vodLineIndex && pb.epIndex == position
            val row = LinearLayout(this@MainActivity)
            row.orientation = LinearLayout.HORIZONTAL
            row.gravity = Gravity.CENTER_VERTICAL
            row.setPadding(dp(14f), dp(12f), dp(14f), dp(12f))
            row.setBackgroundColor(if (selected) c(0xFFFFC107) else Color.TRANSPARENT)

            val fg = if (selected) Color.BLACK else Color.WHITE
            val name = TextView(this@MainActivity).apply {
                text = ep.name
                setTextColor(fg)
                textSize = 16f
                setTypeface(Typeface.DEFAULT, if (selected) Typeface.BOLD else Typeface.NORMAL)
                isSingleLine = true
                ellipsize = TextUtils.TruncateAt.END
            }
            row.addView(name, LinearLayout.LayoutParams(0, WC, 1f))
            if (playing) {
                row.addView(TextView(this@MainActivity).apply {
                    text = "正在播放"
                    setTextColor(if (selected) c(0x99000000) else c(0xFF64B5F6))
                    textSize = 12f
                })
            }
            row.layoutParams = AbsListView.LayoutParams(MP, WC)
            return row
        }
    }

    // ==================== 直播源设置 ====================

    private fun showSourceDialog() {
        if (dialogShowing) return
        dialogShowing = true
        mainHandler.removeCallbacks(hideRunnable)

        val container = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22f), dp(10f), dp(22f), dp(6f))
        }
        container.addView(TextView(this).apply {
            text = "可一次粘贴多个地址（每行一个）：M3U/TXT 直播源、TVBox/影视仓 配置（.json，含电影源）、苹果 CMS 影视接口。加载后自动记住；留空并“恢复默认源”使用内置源。"
            setTextColor(c(0xFFC5C5CE))
            textSize = 14f
        })
        val edit = EditText(this).apply {
            hint = "每行一个地址，例如：\nhttps://xxx/live.txt\nhttps://xxx/tvbox.json\nhttps://xxx/api.php/provide/vod/"
            setText((repo.customLiveLines + repo.customVodLines).joinToString("\n"))
            setSelection(text.length)
            setTextColor(Color.WHITE)
            setHintTextColor(c(0xFF77777F))
            textSize = 14f
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_URI or InputType.TYPE_TEXT_FLAG_MULTI_LINE
            imeOptions = EditorInfo.IME_ACTION_DONE
            maxLines = 6
            gravity = Gravity.TOP or Gravity.START
            setPadding(dp(8f), dp(8f), dp(8f), dp(8f))
        }
        container.addView(edit, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(10f) })
        container.addView(TextView(this).apply {
            text = "当前：直播源 ${repo.liveSourceLines().size} 个（${sourceLabel.ifEmpty { "未加载" }}） · 影视源 ${repo.vodSourceLines().size} 个"
            setTextColor(c(0xFF9C9CA6))
            textSize = 13f
        }, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(8f) })

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        val btnImport = makeButton("从文件导入", compact = true)
        val btnTen = makeButton("一键导入${PlaylistRepository.BUILTIN_VOD_SOURCES.size}个影视源", compact = true)
        val btnDefault = makeButton("恢复默认源", compact = true)
        row.addView(btnImport)
        row.addView(btnTen, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(8f) })
        row.addView(btnDefault, LinearLayout.LayoutParams(WC, WC).apply { leftMargin = dp(8f) })
        container.addView(row, LinearLayout.LayoutParams(MP, WC).apply { topMargin = dp(12f) })

        // 界面语言切换：中文 / English（英文版与中文版同一个 APK，随时可切）
        val btnLang = makeButton(
            if (Lang.isEnglish()) "界面语言：English（点击切换中文）" else "界面语言：中文（点击切换 English）",
            compact = true
        )
        container.addView(btnLang, LinearLayout.LayoutParams(WC, WC).apply { topMargin = dp(10f) })
        btnLang.setOnClickListener {
            val en = Lang.toggle(this)
            sourceDialog?.dismiss()
            Lang.refresh(root)
            if (en) updateControlLabels()
            toast(if (en) "Language: English" else "界面语言：中文")
            mainHandler.postDelayed({ if (!isFinishing && !isDestroyed) showSourceDialog() }, 320L)
        }

        val scroll = ScrollView(this)
        scroll.addView(container)

        btnImport.setOnClickListener {
            sourceDialog?.dismiss()
            pickFile()
        }
        btnTen.setOnClickListener {
            sourceDialog?.dismiss()
            resetVodState(keepSites = false)
            repo.restoreBuiltinVodSources()
            vodSitesRequested = false
            prefetchVodSites()
            toast("已导入内置 ${PlaylistRepository.BUILTIN_VOD_SOURCES.size} 个影视源，点“影视”即可查看")
        }
        btnDefault.setOnClickListener {
            sourceDialog?.dismiss()
            resetVodState(keepSites = false)
            repo.resetSources()
            vodSitesRequested = false
            loadPlaylist(successMessage = "已恢复默认直播源与影视源")
        }

        val dlg = AlertDialog.Builder(this)
            .setTitle("直播源 / 影视源设置")
            .setView(scroll)
            .setPositiveButton("加载地址") { _, _ ->
                val lines = edit.text.toString().split('\n', '\r').map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isEmpty()) {
                    toast("请输入源地址（每行一个）")
                } else {
                    repo.setBatchSources(lines)
                    resetVodState(keepSites = false)
                    vodSitesRequested = false
                    loadPlaylist(successMessage = "已切换源，正在加载 ${lines.size} 个地址")
                }
            }
            .setNegativeButton("取消", null)
            .create()
        dlg.setOnShowListener {
            // 电视上用遥控器输入不方便，不自动弹软键盘；焦点给确定按钮方便直接操作
            val btn = dlg.getButton(AlertDialog.BUTTON_POSITIVE)
            btn?.requestFocus()
        }
        dlg.setOnDismissListener {
            dialogShowing = false
            sourceDialog = null
            if (!loading) {
                when {
                    playbackError != null -> root.post { btnRetry.requestFocus() }
                    channels.isEmpty() -> root.post { btnEmptyRetry.requestFocus() }
                    controlsVisible -> revealControls(true)
                    else -> root.requestFocus()
                }
            }
        }
        sourceDialog = dlg
        dlg.show()
        dlg.window?.decorView?.let { Lang.attach(it) }
    }

    private fun resetVodState(keepSites: Boolean) {
        siteGeneration++
        if (openWhenReady) loadingOverlay.visibility = View.GONE
        openWhenReady = false
        if (!keepSites) vodSites = emptyList()
        vodSiteIndex = 0
        vodClasses = emptyList()
        vodSelectedClass = ""
        vodSearchKeyword = ""
        vodItems.clear()
        vodPage = 1
        vodPageCount = 1
        vodLoading = false
        if (::previewPanel.isInitialized) previewPanel.visibility = View.GONE
        if (::webPanel.isInitialized && webPanel.visibility == View.VISIBLE) hideWebPanel()
        updateVodPager()
    }

    private fun pickFile() {
        try {
            val intent = Intent(Intent.ACTION_GET_CONTENT)
            intent.setType("*/*")
            intent.addCategory(Intent.CATEGORY_OPENABLE)
            startActivityForResult(Intent.createChooser(intent, "选择 M3U / TXT / TVBox 配置(json) 文件"), REQ_PICK_FILE)
        } catch (t: Throwable) {
            toast("系统中没有可用的文件选择器")
        }
    }

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == 1073) {
            if (voicePanel.visibility != View.VISIBLE) return
            val words = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (resultCode == RESULT_OK && !words.isNullOrBlank()) handleVoiceText(words)
            else editVoiceCmd.requestFocus()
            return
        }
        if (requestCode == REQ_PICK_FILE && resultCode == RESULT_OK && data?.data != null) {
            val uri = data.data!!
            loading = true
            playbackError = null
            hideError()
            controlsVisible = false
            controlsOverlay.visibility = View.GONE
            mainHandler.removeCallbacks(hideRunnable)
            loadingOverlay.visibility = View.VISIBLE
            loadingText.text = "正在读取本地文件…"
            executor.execute {
                val text = repo.readTextFromUri(uri)
                mainHandler.post {
                    if (isFinishing) return@post
                    loading = false
                    loadingOverlay.visibility = View.GONE
                    if (text.isNullOrBlank()) {
                        toast("无法读取该文件")
                        if (channels.isEmpty()) root.post { btnEmptyRetry.requestFocus() }
                        else revealControls(true)
                    } else {
                        val importedSites = repo.importVodConfigText(text)
                        if (importedSites.isNotEmpty()) {
                            repo.mergeVodSitesIntoCache(importedSites)
                            val merged = repo.loadVodSites()
                            vodSites = withBackups(if (merged.isNotEmpty()) merged else importedSites)
                            vodSitesRequested = false
                            resetVodState(keepSites = true)
                            toast("已导入 ${vodSites.size} 个影视源，点“影视”查看")
                            revealControls(true)
                        } else {
                            val outcome = repo.parseText(text, "本地文件")
                            applyOutcome(outcome)
                            if (outcome.channels.isEmpty()) toast("文件中没有解析到频道")
                            else toast("已导入 ${outcome.channels.size} 个频道")
                        }
                    }
                }
            }
        }
    }

    // ==================== 返回键 / 遥控器按键 ====================

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        when {
            dialogShowing -> sourceDialog?.dismiss()
            ::voicePanel.isInitialized && voicePanel.visibility == View.VISIBLE -> hideVoicePanel()
            ::webPanel.isInitialized && webPanel.visibility == View.VISIBLE -> {
                if (webCustomView != null) hideWebPanel()
                else if (webView.canGoBack()) webView.goBack()
                else hideWebPanel()
            }
            ::previewPanel.isInitialized && previewPanel.visibility == View.VISIBLE -> hidePreviewPanel()
            ::episodePanel.isInitialized && episodePanel.visibility == View.VISIBLE -> hideEpisodePanel()
            ::vodPanel.isInitialized && vodPanel.visibility == View.VISIBLE -> hideVodPanel()
            panelRoot.visibility == View.VISIBLE -> hidePanel()
            controlsVisible && currentChannel != null -> hideControls()
            else -> super.onBackPressed()
        }
    }

    private fun isVodOverlayVisible(): Boolean =
        (::vodPanel.isInitialized && vodPanel.visibility == View.VISIBLE) ||
            (::episodePanel.isInitialized && episodePanel.visibility == View.VISIBLE) ||
            (::previewPanel.isInitialized && previewPanel.visibility == View.VISIBLE) ||
            (::webPanel.isInitialized && webPanel.visibility == View.VISIBLE) ||
            (::voicePanel.isInitialized && voicePanel.visibility == View.VISIBLE)

    private fun isChildOf(parent: View?, v: View?): Boolean {
        var cur: View? = v
        while (cur != null) {
            if (cur === parent) return true
            val p = cur.parent
            cur = if (p is View) p else null
        }
        return false
    }

    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN) restorePage = null
        if (event.action == KeyEvent.ACTION_DOWN && restoring && vodPlayback == null) restoring = false
        if (currentFocus === editVoiceCmd && voicePanel.visibility == View.VISIBLE &&
            event.keyCode in intArrayOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER) &&
            editVoiceCmd.text.isNotBlank()) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0)
                handleVoiceText(editVoiceCmd.text.toString())
            return true
        }
        if (!dialogShowing && currentFocus !is EditText &&
            (event.keyCode == KeyEvent.KEYCODE_VOICE_ASSIST || event.keyCode == KeyEvent.KEYCODE_SEARCH ||
             event.keyCode == KeyEvent.KEYCODE_ASSIST)) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) {
                if (voicePanel.visibility != View.VISIBLE)
                    openVoicePanel(if (vodPlayback != null || vodPanel.visibility == View.VISIBLE) 0 else 1)
                editVoiceCmd.requestFocus()
                (getSystemService(INPUT_METHOD_SERVICE) as? android.view.inputmethod.InputMethodManager)
                    ?.showSoftInput(editVoiceCmd, android.view.inputmethod.InputMethodManager.SHOW_IMPLICIT)
            }
            return true
        }
        // 影视列表面板：方向键移动高亮、确定键进详情/选集（老盒子 ListView 在触摸模式下常常不响应确定键）
        if (event.action == KeyEvent.ACTION_DOWN && !dialogShowing) {
            val code = event.keyCode
            val okKey = code == KeyEvent.KEYCODE_DPAD_CENTER ||
                code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
            if (isVodOverlayVisible()) {
                if (::voicePanel.isInitialized && voicePanel.visibility == View.VISIBLE) {
                    return super.dispatchKeyEvent(event)
                }
                if (webPanel.visibility == View.VISIBLE) {
                    return super.dispatchKeyEvent(event)
                }
                if (previewPanel.visibility == View.VISIBLE) {
                    return super.dispatchKeyEvent(event)
                }
                if (episodePanel.visibility == View.VISIBLE) {
                    val f = currentFocus
                    if (isChildOf(episodeLineContainer, f)) {
                        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                            episodeList.requestFocus()
                            return true
                        }
                        return super.dispatchKeyEvent(event)
                    }
                    if (f === btnEpClose) {
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_DOWN -> { episodeList.requestFocus(); return true }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                episodeLineContainer.getChildAt(0)?.requestFocus()
                                return true
                            }
                            else -> return super.dispatchKeyEvent(event)
                        }
                    }
                    when {
                        code == KeyEvent.KEYCODE_DPAD_DOWN -> { moveEpisodeSelection(1); return true }
                        code == KeyEvent.KEYCODE_DPAD_UP -> { moveEpisodeSelection(-1); return true }
                        okKey -> { activateSelectedEpisode(); return true }
                    }
                    return super.dispatchKeyEvent(event)
                }
                if (vodPanel.visibility == View.VISIBLE) {
                    val f = currentFocus
                    val onHeader = f === btnVodVoice || f === btnVodSearch || f === btnVodPlatform ||
                        f === btnVodSite || f === btnVodRefresh || f === btnVodClose
                    if (onHeader) {
                        when (code) {
                            KeyEvent.KEYCODE_DPAD_DOWN -> { vodList.requestFocus(); return true }
                            KeyEvent.KEYCODE_DPAD_LEFT -> {
                                when (f) {
                                    btnVodClose -> btnVodRefresh.requestFocus()
                                    btnVodRefresh -> btnVodSite.requestFocus()
                                    btnVodSite -> btnVodPlatform.requestFocus()
                                    btnVodPlatform -> btnVodSearch.requestFocus()
                                    btnVodSearch -> btnVodVoice.requestFocus()
                                    else -> return super.dispatchKeyEvent(event)
                                }
                                return true
                            }
                            KeyEvent.KEYCODE_DPAD_RIGHT -> {
                                when (f) {
                                    btnVodVoice -> btnVodSearch.requestFocus()
                                    btnVodSearch -> btnVodPlatform.requestFocus()
                                    btnVodPlatform -> btnVodSite.requestFocus()
                                    btnVodSite -> btnVodRefresh.requestFocus()
                                    btnVodRefresh -> btnVodClose.requestFocus()
                                    else -> return super.dispatchKeyEvent(event)
                                }
                                return true
                            }
                            else -> return super.dispatchKeyEvent(event)
                        }
                    }
                    if (isChildOf(vodGroupContainer, f)) {
                        if (code == KeyEvent.KEYCODE_DPAD_DOWN) {
                            vodList.requestFocus()
                            return true
                        }
                        return super.dispatchKeyEvent(event)
                    }
                    if (isChildOf(vodPager, f)) {
                        if (code == KeyEvent.KEYCODE_DPAD_UP) {
                            vodList.requestFocus()
                            return true
                        }
                        return super.dispatchKeyEvent(event)
                    }
                    when {
                        code == KeyEvent.KEYCODE_DPAD_DOWN -> { moveVodSelection(1, true); return true }
                        code == KeyEvent.KEYCODE_DPAD_UP -> { moveVodSelection(-1, true); return true }
                        code == KeyEvent.KEYCODE_DPAD_LEFT -> { moveVodSelection(-1, false); return true }
                        code == KeyEvent.KEYCODE_DPAD_RIGHT -> { moveVodSelection(1, false); return true }
                        okKey -> { activateSelectedVodItem(); return true }
                    }
                    return super.dispatchKeyEvent(event)
                }
            }
        }
        if (event.action == KeyEvent.ACTION_DOWN && !dialogShowing && panelRoot.visibility != View.VISIBLE && !isVodOverlayVisible()) {
            val code = event.keyCode
            if (channels.isNotEmpty() && currentChannel != null) {
                if (!controlsVisible) {
                    when (code) {
                        KeyEvent.KEYCODE_DPAD_LEFT -> {
                            switchChannel(-1)
                            return true
                        }

                        KeyEvent.KEYCODE_DPAD_RIGHT -> {
                            switchChannel(1)
                            return true
                        }

                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER,
                        KeyEvent.KEYCODE_DPAD_UP,
                        KeyEvent.KEYCODE_DPAD_DOWN -> {
                            revealControls(true)
                            return true
                        }

                        KeyEvent.KEYCODE_MENU -> {
                            showPanel()
                            return true
                        }

                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            togglePlayPause()
                            return true
                        }

                        KeyEvent.KEYCODE_MEDIA_NEXT,
                        KeyEvent.KEYCODE_CHANNEL_UP -> {
                            switchChannel(1)
                            return true
                        }

                        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                            switchChannel(-1)
                            return true
                        }
                    }
                } else {
                    when (code) {
                        KeyEvent.KEYCODE_MENU -> {
                            showPanel()
                            return true
                        }

                        KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE -> {
                            togglePlayPause()
                            return true
                        }

                        KeyEvent.KEYCODE_MEDIA_NEXT,
                        KeyEvent.KEYCODE_CHANNEL_UP -> {
                            switchChannel(1)
                            return true
                        }

                        KeyEvent.KEYCODE_MEDIA_PREVIOUS,
                        KeyEvent.KEYCODE_CHANNEL_DOWN -> {
                            switchChannel(-1)
                            return true
                        }

                        KeyEvent.KEYCODE_DPAD_CENTER,
                        KeyEvent.KEYCODE_ENTER,
                        KeyEvent.KEYCODE_NUMPAD_ENTER -> {
                            val focused = currentFocus
                            if (focused == null || focused === root) {
                                togglePlayPause()
                                return true
                            }
                        }
                    }
                }
            }
        }
        return super.dispatchKeyEvent(event)
    }

    companion object {
        private const val ALL_GROUP = "全部"
        private const val REQ_PICK_FILE = 1001
        private const val REQ_MIC = 1002
        /** 播放失败时最多自动尝试的备用线路条数（含首条最多试 MAX+1 条，其余留给用户手动“换源”） */
        private const val MAX_AUTO_TRIES = 5
        private const val MP = ViewGroup.LayoutParams.MATCH_PARENT
        private const val WC = ViewGroup.LayoutParams.WRAP_CONTENT
        private const val VOD_COLS = 5
        private val RESIZE_LABELS = listOf("适应", "铺满", "裁剪")
        private val RESIZE_MODES = listOf(
            AspectRatioFrameLayout.RESIZE_MODE_FIT,
            AspectRatioFrameLayout.RESIZE_MODE_FILL,
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM
        )
    }
}
