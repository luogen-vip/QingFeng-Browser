package com.qingfeng.browser

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.graphics.Rect
import android.net.Uri
import android.os.Build
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import android.view.TextureView
import android.view.SurfaceView
import android.view.PixelCopy
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import android.os.Handler
import android.graphics.Canvas
import android.graphics.Bitmap
import android.os.Bundle
import android.util.Rational
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.togetherWith
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.ui.draw.clip
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.qingfeng.browser.browser.BrowserScreen
import com.qingfeng.browser.browser.PageCapture
import com.qingfeng.browser.browser.MainActivityRef
import com.qingfeng.browser.browser.Tabs
import com.qingfeng.browser.browser.VideoControls
import com.qingfeng.browser.browser.VideoState
import com.qingfeng.browser.browser.handleLongClick
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Notifications
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.SettingsStore
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.ToastHost
import com.qingfeng.browser.core.isMobileData
import com.qingfeng.browser.core.launchUrlExternal
import com.qingfeng.browser.core.readText
import com.qingfeng.browser.features.downloads.Downloads
import com.qingfeng.browser.features.update.UpdateChecker
import com.qingfeng.browser.features.shortcuts.AppShortcuts
import com.qingfeng.browser.browser.BrowserUi
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.ConfirmDialog
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import com.qingfeng.browser.ui.tap
import com.qingfeng.browser.ui.theme.QTheme
import com.qingfeng.browser.ui.theme.colors
import kotlinx.coroutines.launch
import java.io.File

class MainActivity : ComponentActivity() {
    private var mobileDataDialogShown = false
    private var lastNetworkMobile = false
    private var pendingShareText: String? = null
    private var pendingNotifResult: ((Boolean) -> Unit)? = null
    private var playbackScreenOn = false
    private var fullscreenVideo = false

    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        val cb = pendingNotifResult
        pendingNotifResult = null
        cb?.invoke(granted)
    }

    /**
     * 网页通知首次真正要弹出时再申请系统通知权限。
     * 仅靠启动时申请一次不够：用户拒绝/跳过过一次，之后网页通知会被系统静默拦截，表现为“点了没反应”。
     */
    fun ensureNotificationPermission(onResult: (Boolean) -> Unit) {
        if (Notifications.granted(this)) { onResult(true); return }
        if (Build.VERSION.SDK_INT < 33 || isFinishing || isDestroyed) { onResult(false); return }
        pendingNotifResult = onResult
        try {
            notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
        } catch (_: Exception) {
            pendingNotifResult = null
            onResult(false)
        }
    }

    private val networkCallback = object : android.net.ConnectivityManager.NetworkCallback() {
        override fun onCapabilitiesChanged(network: android.net.Network, caps: android.net.NetworkCapabilities) {
            val mobile = caps.hasTransport(android.net.NetworkCapabilities.TRANSPORT_CELLULAR)
            if (mobile != lastNetworkMobile) {
                lastNetworkMobile = mobile
                if (mobile) checkMobileData()
            }
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        MainActivityRef.ref = java.lang.ref.WeakReference(this)
        Tabs.activity = java.lang.ref.WeakReference(this)
        App.foreground.value = true
        // 代理必须在第一个 WebView 创建前设置；已经创建的 WebView 不会自动套用新代理。
        try { com.qingfeng.browser.browser.ProxyConfigurator.apply() } catch (_: Exception) { }
        Tabs.init(this)
        AppShortcuts.refresh(this)
        com.qingfeng.browser.festival.FestivalState.start()
        com.qingfeng.browser.festival.HolidayIconSync.apply(this)
        handleIntent(intent)
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            cm.registerDefaultNetworkCallback(networkCallback)
        } catch (_: Exception) { }
        setContent {
            QTheme { AppRoot() }
        }
        applyOrientation(App.settings.value.forceOrientation)
    }

    /** 应用设置里的“屏幕方向”。视频全屏退出时也要回到这里，而不是直接 UNSPECIFIED。 */
    fun applyOrientation(mode: String) {
        requestedOrientation = when (mode) {
            "portrait" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
            "landscape" -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            else -> android.content.pm.ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleIntent(intent)
    }

    private fun handleIntent(intent: Intent?) {
        intent ?: return
        val shortcut = intent.getStringExtra(AppShortcuts.EXTRA_SHORTCUT)
        if (!shortcut.isNullOrBlank()) {
            intent.removeExtra(AppShortcuts.EXTRA_SHORTCUT)
            Router.clear()
            when (shortcut) {
                AppShortcuts.KEY_DOWNLOADS -> Router.push("downloads")
                AppShortcuts.KEY_BOOKMARKS -> Router.push("bookmarks")
                AppShortcuts.KEY_HISTORY -> Router.push("history")
                AppShortcuts.KEY_INCOGNITO -> {
                    Tabs.setIncognitoMode(true)
                    if (Tabs.current == null) Tabs.newTab(incognito = true)
                }
                AppShortcuts.KEY_SEARCH -> {
                    if (Tabs.current == null) Tabs.newTab()
                    BrowserUi.addressing.value = true
                }
            }
            return
        }
        val action = intent.action ?: return
        val data = intent.data
        when (action) {
            Downloads.ACTION_OPEN_FILE, Downloads.ACTION_OPEN_DOWNLOADS, Downloads.ACTION_INSTALL_APK -> {
                if (Downloads.handleIntent(intent)) return
            }
            "com.qingfeng.browser.OPEN_URL" -> {
                val url = intent.getStringExtra("data")
                // 这是导出给外部应用的动作，必须只接受网络地址；否则任意应用都能
                // 往当前网页注入 javascript:/file:/content:/intent:，拿到已登录页面的执行权。
                if (!url.isNullOrBlank() && (url.startsWith("http://") || url.startsWith("https://"))) {
                    Router.clear(); Tabs.openUrl(url)
                }
                return
            }
            "com.qingfeng.browser.LISTEN_OPEN" -> {
                com.qingfeng.browser.browser.Listen.expand()
                return
            }
            Intent.ACTION_VIEW -> {
                if (data != null) {
                    if (data.scheme == "http" || data.scheme == "https") {
                        Router.clear(); Tabs.openUrl(data.toString())
                    } else if (data.scheme == "content" || data.scheme == "file") {
                        openSharedDocument(data)
                    }
                } else if (intent.getStringExtra("com.android.browser.application_id") != null) { }
                return
            }
            Intent.ACTION_SEND -> {
                val text = intent.getStringExtra(Intent.EXTRA_TEXT)
                val stream = intent.getParcelableExtra<Uri>(Intent.EXTRA_STREAM)
                if (stream != null) {
                    openSharedDocument(stream)
                } else if (!text.isNullOrBlank()) {
                    // 应用已经在前台时 onNewIntent 不会再次触发 onResume；
                    // 之前把文本放进 pendingShareText 等 onResume，导致“分享到青枫没反应”。
                    handleSharedText(text)
                }
                return
            }
            Intent.ACTION_WEB_SEARCH -> {
                val q = intent.getStringExtra("query").orEmpty()
                if (q.isNotBlank()) { Router.clear(); Tabs.openInput(q) }
                return
            }
        }
        if ((action == Intent.ACTION_MAIN || action == Intent.ACTION_VIEW) && data != null &&
            (data.scheme == "http" || data.scheme == "https")
        ) { Router.clear(); Tabs.openUrl(data.toString()) }
    }

    private fun openSharedDocument(uri: Uri) {
        AppScope.launch(kotlinx.coroutines.Dispatchers.IO) {
            try {
                val name = safeFileName(queryDisplayName(uri))
                val mime = contentResolver.getType(uri) ?: com.qingfeng.browser.core.mimeOf(name)
                val tmp = File(com.qingfeng.browser.core.Files.tmp(this@MainActivity), "share_" + System.currentTimeMillis() + "_" + name)
                contentResolver.openInputStream(uri)?.use { ins -> tmp.outputStream().use { ins.copyTo(it) } }
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                    Router.clear()
                    Router.push("preview", mapOf("path" to tmp.absolutePath, "name" to name, "mime" to mime))
                }
            } catch (e: Exception) {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) { Toasts.show(L("无法打开文件")) }
            }
        }
    }

    private fun handleSharedText(text: String) {
        val clean = text.trim()
        if (clean.isBlank()) return
        val m = Regex("https?://\\S+").find(clean)
        Router.clear()
        if (m != null) Tabs.openUrl(m.value.trimEnd('。', '，', ',', '.', '）', ')'))
        else Tabs.openInput(clean)
    }

    private fun safeFileName(raw: String): String {
        val name = raw.substringAfterLast('/').substringAfterLast('\\')
            .replace(Regex("[\\\\/:*?\"<>|\\u0000-\\u001f]"), "_")
            .trim().trim('.')
            .ifBlank { "file" }
        return if (name.length > 120) name.take(120) else name
    }

    private fun queryDisplayName(uri: Uri): String {
        try {
            contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                if (c.moveToFirst()) return c.getString(0).orEmpty().ifBlank { "file" }
            }
        } catch (_: Exception) { }
        return uri.lastPathSegment?.substringAfterLast('/') ?: "file"
    }

    override fun onResume() {
        super.onResume()
        App.foreground.value = true
        runCatching { com.qingfeng.browser.browser.Listen.onAppResume() }
        com.qingfeng.browser.festival.FestivalState.refresh(true)
        com.qingfeng.browser.festival.HolidayIconSync.apply(this)
        applyOrientation(App.settings.value.forceOrientation)
        syncKeepScreenOn()
        if (Build.VERSION.SDK_INT >= 33 && !Notifications.granted(this) && !isFinishing) {
            val sp = getSharedPreferences("permissions", MODE_PRIVATE)
            if (!sp.getBoolean("notif_asked", false)) {
                sp.edit().putBoolean("notif_asked", true).apply()
                notifPermission.launch(android.Manifest.permission.POST_NOTIFICATIONS)
            }
        }
        UpdateChecker.autoCheck()
        checkMobileData()
        pendingShareText?.let { text ->
            pendingShareText = null
            handleSharedText(text)
        }
        // 从画中画展开、息屏回来或切换应用回来时，如果仍处在全屏视频，
        // 重新把窗口锁成横屏并恢复沉浸式，否则会变成竖屏容器里的“横屏画面”。
        if (Tabs.fullscreen.value != -1 && !isInPictureInPictureMode) setVideoFullscreen(true)
    }

    private fun checkMobileData() {
        val s = App.settings.value
        if (!s.mobileDataWarn || mobileDataDialogShown || !isMobileData) return
        mobileDataDialogShown = true
        mobileDialog.value = true
    }

    override fun onPause() {
        super.onPause()
        App.foreground.value = false
    }

    override fun onStop() {
        super.onStop()
        Tabs.onStop()
    }

    override fun onDestroy() {
        try {
            val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as android.net.ConnectivityManager
            cm.unregisterNetworkCallback(networkCallback)
        } catch (_: Exception) { }
        super.onDestroy()
    }

    /** 返回键在首页时的退出 */
    fun exitBrowser() {
        try { com.qingfeng.browser.features.WebToolsModule.flush() } catch (_: Exception) { }
        val s = App.settings.value
        if (s.clearHistoryOnExit) com.qingfeng.browser.features.history.History.clearAll()
        val kinds = buildSet {
            if (s.clearCacheOnExit) add(com.qingfeng.browser.features.permissions.ClearKinds.CACHE)
            if (s.clearCookiesOnExit) add(com.qingfeng.browser.features.permissions.ClearKinds.COOKIES)
            if (s.clearDownloadsOnExit) add(com.qingfeng.browser.features.permissions.ClearKinds.DOWNLOADS)
        }
        if (s.exitPolicy == "close") Tabs.exitApp() else Tabs.saveState()
        if (kinds.isEmpty()) {
            finish()
            return
        }
        // 退出清理必须等真实删除完成再结束 Activity：直接 finish 可能让进程先被杀掉。
        AppScope.launch {
            try {
                withContext(Dispatchers.IO) {
                    com.qingfeng.browser.features.permissions.ClearData.clear(kinds, null, true)
                }
            } catch (_: Exception) { }
            withContext(Dispatchers.Main) { finish() }
        }
    }

    // ---------- 视频全屏与画中画 ----------

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        val tabId = Tabs.fullscreen.value
        if (tabId == -1) return
        val s = App.settings.value
        if (!s.videoFloating) return
        if (Build.VERSION.SDK_INT < 26 || !packageManager.hasSystemFeature(android.content.pm.PackageManager.FEATURE_PICTURE_IN_PICTURE)) return
        try {
            val view = Tabs.byId(tabId)?.page?.fullscreenView
            val w = view?.width?.takeIf { it > 0 } ?: 16
            val h = view?.height?.takeIf { it > 0 } ?: 9
            val params = PictureInPictureParams.Builder().setAspectRatio(Rational(w.coerceAtMost(h * 2), h.coerceAtMost(w * 2))).build()
            if (!enterPictureInPictureMode(params)) exitFullscreen(tabId)
        } catch (_: Exception) { }
    }

    override fun onPictureInPictureModeChanged(isInPictureInPictureMode: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPictureInPictureMode, newConfig)
        if (!isInPictureInPictureMode) {
            val tabId = Tabs.fullscreen.value
            if (tabId == -1) return
            // 从画中画“展开”和“关闭窗口”都会走这里，且回调可能早于 onResume。
            // 延后几百毫秒再判断前台状态：展开时 onResume 已把 App.foreground 置 true，
            // 关闭时仍在后台，则退出全屏，不会留下一个后台横屏页面。
            window.decorView.postDelayed({
                if (Tabs.fullscreen.value != tabId) return@postDelayed
                if (App.foreground.value) {
                    setVideoFullscreen(true)
                } else {
                    exitFullscreen(tabId)
                    setVideoFullscreen(false)
                }
            }, 500)
        }
    }

    fun exitFullscreen(tabId: Int) {
        val p = Tabs.byId(tabId)?.page
        // 先取走 callback 再触发，避免 WebView 同步回调 onHideCustomView 时重复进入这里。
        val cb = p?.customViewCallback
        p?.customViewCallback = null
        p?.fullscreenView = null
        if (Tabs.fullscreen.value == tabId) Tabs.fullscreen.value = -1
        try { cb?.onCustomViewHidden() } catch (_: Exception) { }
        setVideoFullscreen(false)
    }

    /**
     * 网页视频全屏时真正进入沉浸式横屏：隐藏状态栏/导航栏并强制横屏。
     * 只把 custom view 铺满 Compose 区域而保留系统栏，看起来就是“只横屏、没全屏”。
     */
    fun setVideoFullscreen(on: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (on) {
            controller.hide(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                androidx.core.view.WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_SENSOR_LANDSCAPE
            fullscreenVideo = true
            syncKeepScreenOn()
        } else {
            controller.show(androidx.core.view.WindowInsetsCompat.Type.systemBars())
            applyOrientation(App.settings.value.forceOrientation)
            fullscreenVideo = false
            syncKeepScreenOn()
        }
    }

    /** 网页内嵌视频播放时保持亮屏；暂停/结束后按设置和全屏状态恢复。 */
    fun setPlaybackScreenOn(on: Boolean) {
        playbackScreenOn = on
        syncKeepScreenOn()
    }

    /** 汇总所有亮屏原因：设置里的屏幕常亮、视频播放、视频全屏。 */
    fun syncKeepScreenOn() {
        val keep = App.settings.value.keepScreenOn || playbackScreenOn || fullscreenVideo
        if (keep) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        } else {
            window.clearFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        }
    }

    override fun onKeyDown(keyCode: Int, event: android.view.KeyEvent?): Boolean {
        if (Router.top?.name == "reader_view") {
            when (keyCode) {
                android.view.KeyEvent.KEYCODE_VOLUME_DOWN -> {
                    com.qingfeng.browser.features.reader.ReaderViewScroll.turn(1)
                    return true
                }
                android.view.KeyEvent.KEYCODE_VOLUME_UP -> {
                    com.qingfeng.browser.features.reader.ReaderViewScroll.turn(-1)
                    return true
                }
            }
        }
        return super.onKeyDown(keyCode, event)
    }

    override fun onBackPressed() {
        val tabId = Tabs.fullscreen.value
        if (tabId != -1) { exitFullscreen(tabId); return }
        @Suppress("DEPRECATION")
        super.onBackPressed()
    }

    companion object {
        val mobileDialog = androidx.compose.runtime.mutableStateOf(false)
    }
}

@Composable
private fun SpacerH() = androidx.compose.foundation.layout.Spacer(Modifier.height(14.dp))
@Composable
private fun SpacerW() = androidx.compose.foundation.layout.Spacer(Modifier.width(8.dp))

@Composable
private fun AppRoot() {
    val stack by Router.stack.collectAsState()
    val fs by Tabs.fullscreen.collectAsState()
    Box(Modifier.fillMaxSize()) {
        BrowserScreen()
        // 二级页面覆盖层
        SubPageHost(stack)
        ToastHost()
        if (fs != -1) FullscreenVideo(fs)
        com.qingfeng.browser.features.downloads.DownloadConfirmHost()
        com.qingfeng.browser.features.downloads.DownloadFinishedHost()
        if (MainActivity.mobileDialog.value) {
            var never by remember { mutableStateOf(false) }
            com.qingfeng.browser.ui.QDialog(
                onDismiss = { MainActivity.mobileDialog.value = false },
                title = L("正在使用移动数据"),
                buttons = {
                    QButton(L("知道了"), {
                        if (never) SettingsStore.update { it.copy(mobileDataWarn = false) }
                        MainActivity.mobileDialog.value = false
                    }, Modifier.fillMaxWidth(), style = BtnStyle.Primary)
                },
            ) {
                QText(L("当前网络为移动数据，浏览网页、加载图片和下载文件会消耗流量。"), fontSize = 14.sp)
                SpacerH()
                Row(verticalAlignment = Alignment.CenterVertically) {
                    com.qingfeng.browser.ui.QCheck(never, { never = it })
                    SpacerW()
                    QText(L("不再提示"), fontSize = 14.sp)
                }
            }
        }
    }
}

/** 二级页面：右侧滑入覆盖。用 AnimatedContent 保留退场页面，避免返回时闪一下浏览器首页。 */
@Composable
private fun SubPageHost(stack: List<Router.Page>) {
    // 二级页统一消费系统返回键。之前只有打开该页面的按钮自己调 Router.pop()，
    // 系统返回会落到下面的 BrowserScreen，先去执行网页后退，看起来就像“阅读模式按返回没反应”，
    // 再点左上角返回时浏览器历史已经退到首页，于是直接回到了 App 主页。
    BackHandler(enabled = stack.isNotEmpty()) { Router.pop() }
    // 保留每个二级页面的滚动位置：key 只跟页面本身有关，不能带 stack.size，
    // 否则从协议页返回关于页时会被当成新页面，滚动位置丢失并出现闪屏。
    val stateHolder = rememberSaveableStateHolder()
    val tc = colors()
    AnimatedContent(
        targetState = stack.lastOrNull(),
        transitionSpec = {
            // 覆盖页从一开始就是实心白面，只做位移，不做淡入淡出：
            // 旧页面不会在过渡时“透出来”，也不会出现两层页面互相叠影。
            slideInHorizontally(tween(230, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { it / 3 } togetherWith
                slideOutHorizontally(tween(210, easing = androidx.compose.animation.core.FastOutSlowInEasing)) { -it / 16 }
        },
        label = "subpage",
    ) { top ->
        if (top == null) return@AnimatedContent
        val page = Router.registry[top.name] ?: return@AnimatedContent
        val key = "${top.name}:${top.args.hashCode()}"
        // 覆盖页必须自己铺一层不透明底，否则 RSS/设置这类透明根页面会把浏览器首页透上来。
        Box(
            Modifier
                .fillMaxSize()
                .background(Brush.verticalGradient(listOf(tc.bg, tc.bg2))),
        ) {
            stateHolder.SaveableStateProvider(key) { page(top.args) }
        }
    }
}

@Composable
private fun videoTime(seconds: Double): String {
    if (!seconds.isFinite() || seconds <= 0) return "0:00"
    val total = seconds.toLong()
    val h = total / 3600
    val m = (total % 3600) / 60
    val s = total % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, s) else "%d:%02d".format(m, s)
}

@Composable
private fun FullscreenVideo(tabId: Int) {
    // 全屏层自己兜底消费返回键；系统返回、遥控器返回和画中画回来后的返回都先退出全屏。
    BackHandler { MainActivityRef.get()?.exitFullscreen(tabId) }
    val tab = Tabs.byId(tabId) ?: return
    val view = tab.page.fullscreenView ?: return
    val web = tab.page.webView
    var controls by remember { mutableStateOf(true) }
    var snapshot by remember { mutableStateOf(VideoState()) }
    // 拖动/点击时先用本地状态给即时反馈，等页面里的视频真正跟上再交回轮询值。
    // 之前完全等 650ms 轮询，音量条、进度条和倍速都会晚半秒才动，看起来像卡死。
    var seekTarget by remember { mutableStateOf<Float?>(null) }
    var seekSentAt by remember { mutableStateOf(0L) }
    var volumeTarget by remember { mutableStateOf<Float?>(null) }
    var volumeSentAt by remember { mutableStateOf(0L) }
    var rateTarget by remember { mutableStateOf<Float?>(null) }
    var rateSentAt by remember { mutableStateOf(0L) }
    var mutedTarget by remember { mutableStateOf<Boolean?>(null) }
    var mutedSentAt by remember { mutableStateOf(0L) }
    var pausedTarget by remember { mutableStateOf<Boolean?>(null) }
    var pausedSentAt by remember { mutableStateOf(0L) }
    val paused = pausedTarget ?: snapshot.paused
    val muted = mutedTarget ?: snapshot.muted
    val volume = volumeTarget ?: snapshot.volume.toFloat()
    val rate = rateTarget ?: snapshot.rate
    val activity = MainActivityRef.get()
    var gestureStartX by remember { mutableStateOf(0f) }
    var gestureAccum by remember { mutableStateOf(0f) }
    var gestureBrightness by remember { mutableStateOf(-1f) }
    var gestureVolume by remember { mutableStateOf(0f) }

    LaunchedEffect(web) {
        while (true) {
            web?.evaluateJavascript(VideoControls.query()) { raw ->
                var s = VideoControls.parse(raw)
                seekTarget?.let { target ->
                    if (s.hasVideo && kotlin.math.abs(s.progress - target) < 0.03f) {
                        seekTarget = null
                    } else if (s.hasVideo && s.duration > 0) {
                        s = s.copy(time = target * s.duration)
                    } else if (System.currentTimeMillis() - seekSentAt > 1800) {
                        seekTarget = null
                    }
                }
                val now = System.currentTimeMillis()
                volumeTarget?.let { target ->
                    when {
                        s.hasVideo && kotlin.math.abs(s.volume - target) < 0.03 -> volumeTarget = null
                        s.hasVideo && now - volumeSentAt > 1500 -> volumeTarget = null
                        s.hasVideo -> s = s.copy(volume = target.toDouble(), muted = false)
                    }
                }
                rateTarget?.let { target ->
                    when {
                        s.hasVideo && kotlin.math.abs(s.rate - target) < 0.01f -> rateTarget = null
                        s.hasVideo && now - rateSentAt > 1500 -> rateTarget = null
                        s.hasVideo -> s = s.copy(rate = target)
                    }
                }
                mutedTarget?.let { target ->
                    when {
                        s.hasVideo && s.muted == target -> mutedTarget = null
                        s.hasVideo && now - mutedSentAt > 1200 -> mutedTarget = null
                        s.hasVideo -> s = s.copy(muted = target, volume = if (!target && s.volume == 0.0) 1.0 else s.volume)
                    }
                }
                pausedTarget?.let { target ->
                    when {
                        s.hasVideo && s.paused == target -> pausedTarget = null
                        s.hasVideo && now - pausedSentAt > 1200 -> pausedTarget = null
                        s.hasVideo -> s = s.copy(paused = target)
                    }
                }
                snapshot = s
            }
            kotlinx.coroutines.delay(450)
        }
    }
    LaunchedEffect(controls, paused) {
        if (controls && !paused) {
            kotlinx.coroutines.delay(4000)
            controls = false
        }
    }
    DisposableEffect(tabId) {
        val activity = MainActivityRef.get()
        activity?.setVideoFullscreen(true)
        onDispose { activity?.setVideoFullscreen(false) }
    }
    // 全屏时关闭网页自带控制条，只保留青枫这一层；退出全屏再恢复，避免两个暂停键/两条进度条。
    DisposableEffect(web) {
        web?.evaluateJavascript(VideoControls.setControls(false), null)
        onDispose { web?.evaluateJavascript(VideoControls.setControls(true), null) }
    }
    LaunchedEffect(volumeTarget) {
        val v = volumeTarget ?: return@LaunchedEffect
        kotlinx.coroutines.delay(45)
        web?.evaluateJavascript(VideoControls.setVolume(v), null)
    }

    fun send(js: String) {
        web?.evaluateJavascript(js, null)
    }

    // 视频全屏截图：SurfaceView 用 PixelCopy，TextureView 直接取 bitmap，
    // 其他普通 View 用 Canvas 兜底。能截到视频当前帧，而不是网页的静态快照。
    fun captureVideoFrame() {
        val w = view.width
        val h = view.height
        if (w <= 0 || h <= 0) {
            Toasts.show(L("视频还没准备好，请稍后再试"))
            return
        }
        when (val v = view) {
            is SurfaceView -> {
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                if (Build.VERSION.SDK_INT >= 24) {
                    PixelCopy.request(v, bitmap, { result ->
                        if (result == PixelCopy.SUCCESS) {
                            PageCapture.publish(bitmap)
                        } else {
                            bitmap.recycle()
                            Toasts.show(L("视频截图失败，画面可能受版权保护"))
                        }
                    }, Handler(Looper.getMainLooper()))
                } else {
                    val c = Canvas(bitmap)
                    v.draw(c)
                    PageCapture.publish(bitmap)
                }
            }
            is TextureView -> {
                val bitmap = v.bitmap
                if (bitmap != null) PageCapture.publish(bitmap)
                else Toasts.show(L("视频截图失败，画面还没有渲染完成"))
            }
            else -> {
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                val c = Canvas(bitmap)
                v.draw(c)
                PageCapture.publish(bitmap)
            }
        }
    }
    fun downloadVideo() {
        web?.evaluateJavascript(VideoControls.url()) { raw ->
            val text = runCatching { org.json.JSONTokener(raw).nextValue() as? String }.getOrNull().orEmpty()
            if (text.isBlank()) {
                Toasts.show(L("没有找到可下载的视频地址"))
            } else if (text.startsWith("blob:", true) || text.startsWith("data:", true)) {
                Toasts.show(L("这是 blob/data 流，当前 WebView 不能直接下载；可以长按视频复制地址"))
            } else {
                // 很多视频地址是 /video?id=... 或签名直链，URL 路径没有扩展名。
                // 不补 MIME/文件名时 URLUtil 会兜底成 downloadfile.bin，用户改后缀才能播放。
                val lower = text.lowercase()
                val mime = when {
                    lower.contains(".m3u8") -> "application/vnd.apple.mpegurl"
                    lower.contains(".webm") -> "video/webm"
                    lower.contains(".mp3") -> "audio/mpeg"
                    lower.contains(".m4a") -> "audio/mp4"
                    lower.contains(".mov") -> "video/quicktime"
                    else -> "video/mp4"
                }
                val ext = when {
                    lower.contains(".m3u8") -> "m3u8"
                    lower.contains(".webm") -> "webm"
                    lower.contains(".mp3") -> "mp3"
                    lower.contains(".m4a") -> "m4a"
                    lower.contains(".mov") -> "mov"
                    else -> "mp4"
                }
                val base = text.substringBefore('?').substringAfterLast('/')
                    .substringAfterLast(':').takeIf { it.contains('.') }
                    ?.let { com.qingfeng.browser.features.downloads.Downloads.safeName(it) }
                    ?: "视频-${System.currentTimeMillis()}.$ext"
                val name = if (base.contains('.')) base else "$base.$ext"
                Downloads.submit(
                    text, com.qingfeng.browser.core.Http.ua(), null, mime, tab.page.url,
                    suggestedName = name,
                )
            }
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx ->
                FrameLayout(ctx).apply {
                    setBackgroundColor(android.graphics.Color.BLACK)
                    (view.parent as? ViewGroup)?.removeView(view)
                    addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                }
            },
            update = { fl ->
                (view.parent as? ViewGroup)?.let { if (it !== fl) { it.removeView(view); fl.addView(view, FrameLayout.LayoutParams(-1, -1)) } }
            },
        )

        // 这层必须放在控件下面。之前它盖在返回/画中画按钮上，点击只会切换控件显隐，
        // 看起来就是“返回键和画中画按钮完全没反应”。
        Box(
            Modifier.fillMaxSize()
                .tap { controls = !controls }
                .pointerInput(view) {
                    detectVerticalDragGestures(
                        onDragStart = { offset ->
                            gestureStartX = offset.x
                            gestureAccum = 0f
                            gestureBrightness = activity?.window?.attributes?.screenBrightness?.takeIf { it >= 0f } ?: 0.5f
                            gestureVolume = volumeTarget ?: snapshot.volume.toFloat()
                        },
                        onVerticalDrag = { change, dy ->
                            gestureAccum += dy
                            val height = size.height.coerceAtLeast(1)
                            if (gestureStartX < size.width / 2f) {
                                // 左半边：屏幕亮度，基于窗口属性，不永久改系统亮度设置。
                                val v = (gestureBrightness - gestureAccum / height * 1.8f).coerceIn(0.02f, 1f)
                                activity?.window?.let { win ->
                                    val attrs = win.attributes
                                    attrs.screenBrightness = v
                                    win.attributes = attrs
                                }
                            } else {
                                // 右半边：视频音量，沿用现有 volumeTarget 的防回跳逻辑。
                                val v = (gestureVolume - gestureAccum / height * 1.8f).coerceIn(0f, 1f)
                                volumeTarget = v
                                volumeSentAt = System.currentTimeMillis()
                            }
                            change.consume()
                        },
                        onDragEnd = {
                            if (gestureStartX >= size.width / 2f) {
                                Toasts.show(L("音量 %d%%").format(((volumeTarget ?: gestureVolume) * 100).toInt()))
                            }
                        },
                    )
                },
        )

        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.TopStart)) {
            Row(
                Modifier.fillMaxWidth().background(Color(0x88000000)).statusBarsPadding().padding(horizontal = 4.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                QIconButton("back", { MainActivityRef.get()?.exitFullscreen(tabId) }, tint = Color.White)
                QText(tab.page.title, color = Color.White, fontSize = 15.sp, maxLines = 1, modifier = Modifier.weight(1f))
                QIconButton("camera", { captureVideoFrame() }, tint = Color.White)
                QIconButton("download", { downloadVideo() }, tint = Color.White)
                QIconButton("pip", {
                    try {
                        if (Build.VERSION.SDK_INT >= 26) {
                            val w = view.width.takeIf { it > 0 } ?: 16
                            val h = view.height.takeIf { it > 0 } ?: 9
                            MainActivityRef.get()?.enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(w, h)).build())
                        }
                    } catch (_: Exception) {
                        Toasts.show(L("当前系统不支持画中画"))
                    }
                }, tint = Color.White)
            }
        }

        if (controls) {
            Box(Modifier.align(Alignment.Center), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.size(58.dp).clip(androidx.compose.foundation.shape.CircleShape)
                        .background(Color(0x66000000)).tap {
                            val next = !paused
                            pausedTarget = next
                            pausedSentAt = System.currentTimeMillis()
                            send(VideoControls.playPause())
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    com.qingfeng.browser.ui.Icon(
                        if (paused) "play" else "pause",
                        tint = Color.White,
                        size = 28.dp,
                    )
                }
            }
        }

        AnimatedVisibility(visible = controls, enter = fadeIn(), exit = fadeOut(), modifier = Modifier.align(Alignment.BottomCenter)) {
            Column(
                Modifier.fillMaxWidth().background(Color(0x99000000)).navigationBarsPadding().padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val shownTime = seekTarget?.let { it * snapshot.duration } ?: snapshot.time
                    QText(videoTime(shownTime), color = Color.White, fontSize = 12.sp, modifier = Modifier.width(46.dp))
                    QSlider(
                        seekTarget ?: snapshot.progress,
                        { v -> seekTarget = v },
                        Modifier.weight(1f),
                        onValueChangeFinished = {
                            seekTarget?.let {
                                seekSentAt = System.currentTimeMillis()
                                send(VideoControls.seek(it))
                            }
                        },
                    )
                    QText(videoTime(snapshot.duration), color = Color.White, fontSize = 12.sp, modifier = Modifier.width(46.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QIconButton(if (muted || volume == 0f) "mute" else "volume", {
                        val next = !muted
                        mutedTarget = next
                        mutedSentAt = System.currentTimeMillis()
                        // 取消静音时如果本地显示的音量是 0，同步把滑块抬到 1，避免“有声音按钮却没有声音”。
                        if (!next && volume == 0f) {
                            volumeTarget = 1f
                            volumeSentAt = System.currentTimeMillis()
                        }
                        send(VideoControls.setMuted(next))
                    }, tint = Color.White, size = 34.dp, iconSize = 18.dp)
                    QSlider(
                        volume.coerceIn(0f, 1f),
                        { v ->
                            volumeTarget = v
                            volumeSentAt = System.currentTimeMillis()
                        },
                        Modifier.width(90.dp),
                        onValueChangeFinished = {
                            volumeTarget?.let {
                                volumeSentAt = System.currentTimeMillis()
                                send(VideoControls.setVolume(it))
                            }
                        },
                    )
                    Spacer(Modifier.width(6.dp))
                    Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                        listOf(0.5f, 0.75f, 1f, 1.25f, 1.5f, 2f).forEach { r ->
                            QButton(
                                if (r == 1f) "1x" else "${r}x",
                                {
                                    rateTarget = r
                                    rateSentAt = System.currentTimeMillis()
                                    send(VideoControls.setRate(r))
                                },
                                style = if (rate == r) BtnStyle.Primary else BtnStyle.Text,
                                height = 30.dp,
                                fontSize = 11.sp,
                            )
                            Spacer(Modifier.width(2.dp))
                        }
                    }
                }
            }
        }
    }
}

