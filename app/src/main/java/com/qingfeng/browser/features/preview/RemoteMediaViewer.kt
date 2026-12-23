package com.qingfeng.browser.features.preview

import android.net.Uri
import android.webkit.CookieManager
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.ui.PlayerView
import com.qingfeng.browser.core.App
import com.qingfeng.browser.core.Http
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.core.copyToClipboard
import com.qingfeng.browser.core.shareText
import com.qingfeng.browser.features.resources.ResourceThumb
import com.qingfeng.browser.ui.ActionBar
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import kotlinx.coroutines.delay
import kotlin.math.abs

/** 页面资源里的远程视频/音频：用 ExoPlayer 在覆盖页里播放，不再把网页塞到后台标签。 */
@Composable
fun RemoteMediaViewerScreen(args: Map<String, String>) {
    val ctx = LocalContext.current
    val url = args["url"].orEmpty()
    val name = args["name"].orEmpty().ifBlank { url.substringAfterLast('/').ifBlank { L("媒体") } }
    val referer = args["referer"].orEmpty()
    val cover = args["cover"].orEmpty()
    val video = args["video"] != "0"
    BackHandler { Router.pop() }
    if (url.isBlank()) {
        ActionBar(L("媒体播放"), { Router.pop() })
        QText(L("媒体地址为空"), modifier = Modifier.padding(20.dp))
        return
    }

    val player = remember(url) {
        val headers = HashMap<String, String>()
        headers["User-Agent"] = Http.ua()
        headers["Accept"] = "video/*,audio/*,*/*;q=0.8"
        if (referer.isNotBlank()) headers["Referer"] = referer
        try {
            CookieManager.getInstance().getCookie(url)?.takeIf { it.isNotBlank() }?.let { headers["Cookie"] = it }
        } catch (_: Exception) { }
        val source = DefaultHttpDataSource.Factory()
            .setDefaultRequestProperties(headers)
            .setAllowCrossProtocolRedirects(true)
        ExoPlayer.Builder(ctx)
            .setMediaSourceFactory(DefaultMediaSourceFactory(source))
            .build().apply {
                setMediaItem(MediaItem.fromUri(Uri.parse(url)))
                prepare()
                playWhenReady = true
            }
    }
    DisposableEffect(player) {
        onDispose { player.release() }
    }
    var playing by remember { mutableStateOf(true) }
    var pos by remember { mutableLongStateOf(0L) }
    var dur by remember { mutableLongStateOf(0L) }
    var seekTarget by remember { mutableStateOf<Float?>(null) }
    var seekSentAt by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = e.message ?: L("无法播放此媒体") }
        }
        player.addListener(l)
        try {
            while (true) {
                delay(450)
                pos = player.currentPosition.coerceAtLeast(0L)
                dur = player.duration.takeIf { it > 0 } ?: 0L
                playing = player.isPlaying
                seekTarget?.let { target ->
                    if (dur > 0) {
                        val actual = pos.toFloat() / dur
                        if (abs(actual - target) < 0.02f) seekTarget = null
                        else if (System.currentTimeMillis() - seekSentAt > 1800) seekTarget = null
                    } else seekTarget = null
                }
            }
        } finally {
            player.removeListener(l)
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        ActionBar(name, { Router.pop() }) {
            QIconButton("copy", { copyToClipboard(App.ctx, url); Toasts.show(L("已复制媒体地址")) }, tint = Color.White)
            QIconButton("share", { shareText(App.ctx, url) }, tint = Color.White)
        }
        Box(Modifier.fillMaxSize()) {
            if (video) {
                AndroidView(
                    factory = { PlayerView(it).apply { useController = false; this.player = player } },
                    update = { it.player = player },
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(Modifier.align(Alignment.Center).padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    if (cover.isNotBlank()) {
                        ResourceThumb(cover, referer, 220.dp, fallbackIcon = "volume")
                    } else {
                        ResourceThumb("", referer, 220.dp, fallbackIcon = "volume")
                    }
                    Spacer(Modifier.height(18.dp))
                    QText(name, color = Color.White, fontSize = 18.sp, maxLines = 3)
                }
            }
            error?.let {
                Box(Modifier.align(Alignment.Center).background(Color(0xCC000000)).padding(18.dp)) {
                    QText(L("无法播放：%s").format(it), color = Color(0xFFFFB4AB), fontSize = 13.sp)
                }
            }
            Column(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().background(Color(0x99000000))
                    .padding(horizontal = 12.dp, vertical = 8.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val shown = seekTarget?.let { if (dur > 0) (it * dur).toLong() else pos } ?: pos
                    QText(fmtMediaTime(shown), color = Color.White, fontSize = 12.sp, modifier = Modifier.width(48.dp))
                    QSlider(
                        seekTarget ?: if (dur > 0) pos.toFloat() / dur else 0f,
                        { v -> seekTarget = v },
                        Modifier.weight(1f),
                        onValueChangeFinished = {
                            seekTarget?.let {
                                if (dur > 0) {
                                    seekSentAt = System.currentTimeMillis()
                                    player.seekTo((it * dur).toLong())
                                }
                            }
                        },
                    )
                    QText(fmtMediaTime(dur), color = Color.White, fontSize = 12.sp, modifier = Modifier.width(48.dp))
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    QIconButton(if (playing) "pause" else "play", {
                        if (playing) player.pause() else player.play()
                    }, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    QText(name, color = Color.White, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
                }
            }
        }
    }
}
