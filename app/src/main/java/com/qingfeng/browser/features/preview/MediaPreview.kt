package com.qingfeng.browser.features.preview

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.PlayerView
import android.net.Uri
import com.qingfeng.browser.core.L
import com.qingfeng.browser.ui.Icon
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QSlider
import com.qingfeng.browser.ui.QText
import java.io.File
import kotlinx.coroutines.delay

fun fmtMediaTime(ms: Long): String {
    val s = (ms / 1000).coerceAtLeast(0)
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

/** 视频 / 音频预览（Media3 ExoPlayer，自定义控制条） */
@Composable
fun MediaPreview(path: String, video: Boolean) {
    val ctx = LocalContext.current
    val player = remember(path) {
        ExoPlayer.Builder(ctx).build().apply {
            setMediaItem(MediaItem.fromUri(Uri.fromFile(File(path))))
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
    var seeking by remember { mutableStateOf<Float?>(null) }
    var seekSentAt by remember { mutableLongStateOf(0L) }
    var error by remember { mutableStateOf(false) }
    LaunchedEffect(player) {
        val l = object : Player.Listener {
            override fun onPlayerError(e: PlaybackException) { error = true }
        }
        player.addListener(l)
        try {
            while (true) {
                delay(500)
                pos = player.currentPosition
                dur = player.duration.takeIf { it > 0 } ?: 0L
                playing = player.isPlaying
                // 松手后本地保留目标位置，等播放器真正 seek 过去再交回实时位置；
                // 否则松手瞬间 UI 会先跳回旧位置，看起来就是进度条先向左抖一下。
                seeking?.let { target ->
                    if (dur > 0 && kotlin.math.abs(pos.toFloat() / dur - target) < 0.02f) {
                        seeking = null
                    } else if (System.currentTimeMillis() - seekSentAt > 1800) {
                        seeking = null
                    }
                }
            }
        } finally {
            player.removeListener(l)
        }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        if (video) {
            AndroidView(
                factory = { PlayerView(it).apply { useController = false; this.player = player } },
                update = { it.player = player },
                modifier = Modifier.fillMaxSize(),
            )
        } else {
            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                FileThumb(path, File(path).name, 120.dp)
                Spacer(Modifier.height(16.dp))
                QText(File(path).name, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 2)
            }
        }
        if (error) {
            Box(Modifier.align(Alignment.Center).background(Color(0xAA000000)).padding(16.dp)) {
                QText(L("无法播放此文件"), color = Color.White, fontSize = 14.sp)
            }
        }
        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth()
                .background(Color(0x99000000)).padding(horizontal = 12.dp, vertical = 6.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                val f = seeking ?: if (dur > 0) pos.toFloat() / dur else 0f
                QSlider(f, { v -> seeking = v }, Modifier.weight(1f), onValueChangeFinished = {
                    seeking?.let {
                        if (dur > 0) {
                            seekSentAt = System.currentTimeMillis()
                            player.seekTo((it * dur).toLong())
                        }
                    }
                })
                Spacer(Modifier.width(10.dp))
                QText(
                    "${fmtMediaTime(if (seeking != null && dur > 0) (seeking!! * dur).toLong() else pos)} / ${fmtMediaTime(dur)}",
                    color = Color.White, fontSize = 12.sp,
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                QIconButton(if (playing) "pause" else "play", { if (playing) player.pause() else player.play() }, tint = Color.White)
                Spacer(Modifier.width(8.dp))
                QText(File(path).name, color = Color.White, fontSize = 13.sp, maxLines = 1, modifier = Modifier.weight(1f))
            }
        }
    }
}
