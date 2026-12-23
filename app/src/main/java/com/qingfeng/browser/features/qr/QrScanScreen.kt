package com.qingfeng.browser.features.qr

import android.Manifest
import android.content.Intent
import android.media.AudioManager
import android.media.ToneGenerator
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import android.view.TextureView
import android.view.ViewGroup
import android.widget.FrameLayout
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.foundation.layout.offset
import androidx.compose.ui.graphics.Color as ComposeColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.qingfeng.browser.browser.MainActivityRef
import com.qingfeng.browser.browser.QrClassifier
import com.qingfeng.browser.browser.QrPayload
import com.qingfeng.browser.browser.QrTools
import com.qingfeng.browser.core.AppScope
import com.qingfeng.browser.core.L
import com.qingfeng.browser.core.Router
import com.qingfeng.browser.core.Toasts
import com.qingfeng.browser.ui.BtnStyle
import com.qingfeng.browser.ui.QButton
import com.qingfeng.browser.ui.QIconButton
import com.qingfeng.browser.ui.QText
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** 摄像头扫一扫：实时预览 + ZXing 解 YUV 帧，支持二维码、条码和微信/支付宝等链接分类。 */
@Composable
fun QrScanScreen() {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    var result by remember { mutableStateOf<QrPayload?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var torch by remember { mutableStateOf(false) }
    var epoch by remember { mutableStateOf(0) }
    var textureReady by remember { mutableStateOf(false) }
    var textureView by remember { mutableStateOf<TextureView?>(null) }
    var controller by remember { mutableStateOf<QrCameraController?>(null) }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }

    // 真正识别成功才响提示音，不模拟“假成功”。
    fun beep() {
        try {
            val tone = ToneGenerator(AudioManager.STREAM_MUSIC, 55)
            tone.startTone(ToneGenerator.TONE_PROP_BEEP, 140)
            AppScope.launch {
                delay(180)
                try { tone.release() } catch (_: Exception) { }
            }
        } catch (_: Exception) { }
    }

    fun accept(text: String) {
        beep()
        result = QrClassifier.classify(text)
        torch = false
        controller?.release()
        controller = null
    }

    fun stopCamera() {
        controller?.release()
        controller = null
        torch = false
    }

    BackHandler {
        stopCamera()
        Router.pop()
    }

    LaunchedEffect(Unit) {
        if (!granted) permission.launch(Manifest.permission.CAMERA)
    }

    DisposableEffect(Unit) {
        onDispose { stopCamera() }
    }
    // 扫码页固定竖屏：系统旋转/浏览器强制横屏会让 Camera2 预览按错误方向铺满，
    // 竖着的二维码看起来是横的，取景框和实际画面也对不上。
    DisposableEffect(Unit) {
        val activity = MainActivityRef.get()
        val old = activity?.requestedOrientation
        try {
            activity?.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_PORTRAIT
        } catch (_: Exception) { }
        onDispose {
            try {
                activity?.requestedOrientation = old ?: ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            } catch (_: Exception) { }
        }
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP -> stopCamera()
                Lifecycle.Event.ON_START -> if (granted && result == null) epoch++
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            stopCamera()
        }
    }

    LaunchedEffect(granted, textureReady, epoch, result) {
        if (granted && textureReady && result == null && controller == null) {
            val tv = textureView ?: return@LaunchedEffect
            val c = QrCameraController(
                ctx, tv,
                { raw ->
                    accept(raw)
                },
                { msg ->
                    error = msg
                    controller?.release()
                    controller = null
                },
            )
            controller = c
            c.start()
            c.applyTransform()
            // 锁定竖屏/进入页面后系统还会再改一次显示旋转，等一帧再校正一次相机矩阵。
            delay(320)
            c.applyTransform()
        }
    }

    val picker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            val text = QrTools.decodeUri { ctx.contentResolver.openInputStream(uri) }
            if (text == null) QrTools.toastNoQr() else {
                stopCamera()
                accept(text)
            }
        }
    }

    Box(Modifier.fillMaxSize().background(ComposeColor.Black)) {
        if (granted) {
            AndroidView(
                factory = { viewCtx ->
                    // 外面必须再包一层 MATCH_PARENT 的 FrameLayout。直接返回 TextureView 时，
                    // AndroidView 在某些 Compose 版本里会按默认尺寸测量，结果就是上下黑边。
                    FrameLayout(viewCtx).also { fl ->
                        val tv = TextureView(viewCtx)
                        textureView = tv
                        tv.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
                            override fun onSurfaceTextureAvailable(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                                textureReady = true
                                controller?.applyTransform()
                            }

                            override fun onSurfaceTextureSizeChanged(surface: android.graphics.SurfaceTexture, width: Int, height: Int) {
                                controller?.applyTransform()
                            }

                            override fun onSurfaceTextureDestroyed(surface: android.graphics.SurfaceTexture): Boolean {
                                textureReady = false
                                stopCamera()
                                return true
                            }

                            override fun onSurfaceTextureUpdated(surface: android.graphics.SurfaceTexture) { }
                        }
                        fl.addView(tv, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
                        // 布局真正变化后再校正一次矩阵，避免刚进入页面按旧尺寸裁切。
                        tv.addOnLayoutChangeListener { _, _, _, _, _, _, _, _, _ -> controller?.applyTransform() }
                    }
                },
                // 全屏铺满，取景框保留在中间；控制器按旋转后的尺寸中心裁切，
                // 既不会上下黑边，也不会把二维码拉伸变形。
                modifier = Modifier.fillMaxSize(),
            )
        }

        // 取景框：全屏预览上叠加扫码线和四角框，画面本身不再被限制在中间一条。
        val scanAnim = rememberInfiniteTransition(label = "qr-scan")
        val scanY by scanAnim.animateFloat(
            0f, 1f,
            animationSpec = infiniteRepeatable(tween(1800), RepeatMode.Reverse),
            label = "qr-scan-y",
        )
        Box(
            Modifier.align(Alignment.Center).size(240.dp)
                .border(2.dp, ComposeColor.White.copy(alpha = 0.9f), RoundedCornerShape(18.dp)),
        ) {
            Box(
                Modifier.fillMaxWidth(0.84f).height(2.dp)
                    .align(Alignment.TopCenter)
                    .offset(y = 230.dp * scanY)
                    .background(ComposeColor(0xFF5B8CFF)),
            )
        }

        // 顶部
        Row(
            Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            QIconButton("close", {
                stopCamera()
                Router.pop()
            }, tint = ComposeColor.White)
            QText(L("扫一扫"), color = ComposeColor.White, fontSize = 17.sp, modifier = Modifier.weight(1f).padding(start = 8.dp))
            QIconButton("image", { picker.launch("image/*") }, tint = ComposeColor.White)
        }

        Column(
            Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            error?.let {
                QText(it, color = ComposeColor(0xFFFF8A80), fontSize = 13.sp, modifier = Modifier.padding(bottom = 10.dp))
            }
            if (!granted) {
                QText(
                    L("需要相机权限才能实时扫码。也可以直接上传本地图片识别。"),
                    color = ComposeColor.White, fontSize = 14.sp,
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    QButton(L("允许相机"), { permission.launch(Manifest.permission.CAMERA) }, style = BtnStyle.Primary)
                    QButton(L("去系统设置"), {
                        try {
                            ctx.startActivity(
                                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName))
                                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } catch (_: Exception) { }
                    }, style = BtnStyle.Outline)
                }
            } else {
                QText(L("把二维码/条码放入框内，识别后不会自动打开链接"), color = ComposeColor.White.copy(alpha = 0.85f), fontSize = 13.sp)
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    QIconButton("lightning", {
                        val next = !torch
                        val ok = controller?.setTorch(next) == true
                        if (ok) {
                            torch = next
                        } else {
                            // 不要把黄色按钮当成灯已亮：相机被占用/无闪光灯时明确提示。
                            torch = false
                            Toasts.show(L("手电筒没有成功打开，请返回重进扫一扫"))
                        }
                    }, tint = if (torch) ComposeColor(0xFFFFD54F) else ComposeColor.White)
                    QIconButton("image", { picker.launch("image/*") }, tint = ComposeColor.White)
                    if (error != null) {
                        QButton(L("重试"), {
                            error = null
                            stopCamera()
                            epoch++
                        }, style = BtnStyle.Primary)
                    }
                }
            }
        }
    }

    result?.let { payload ->
        QrResultDialog(payload, onDismiss = { result = null }, onOpenUrl = { Router.clear() })
    }
}

