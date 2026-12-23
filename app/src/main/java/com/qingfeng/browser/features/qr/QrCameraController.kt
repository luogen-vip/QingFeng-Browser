package com.qingfeng.browser.features.qr

import android.content.Context
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.hardware.camera2.CameraCaptureSession
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraDevice
import android.hardware.camera2.CameraManager
import android.hardware.camera2.CaptureRequest
import android.media.ImageReader
import android.os.Handler
import android.os.HandlerThread
import android.os.Looper
import android.os.SystemClock
import android.util.Size
import android.view.Surface
import android.view.TextureView
import android.view.WindowManager
import android.util.Range
import com.qingfeng.browser.browser.QrTools
import com.qingfeng.browser.core.L
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Camera2 实时扫码。只取 YUV 的 Y 平面交给 ZXing，不把每帧转成 JPEG，
 * 避免预览卡顿；识别到内容后停止重复请求，由界面负责关闭。
 */
class QrCameraController(
    private val context: Context,
    private val textureView: TextureView,
    private val onText: (String) -> Unit,
    private val onError: (String) -> Unit,
) {
    private val manager = context.getSystemService(Context.CAMERA_SERVICE) as? CameraManager
    private val mainHandler = Handler(Looper.getMainLooper())
    private val decoding = AtomicBoolean(false)
    private val decoder = Executors.newSingleThreadExecutor { r -> Thread(r, "qf-qr-decode").apply { isDaemon = true } }
    private val delivered = AtomicBoolean(false)
    @Volatile private var lastDecodeAt = 0L
    private var thread: HandlerThread? = null
    private var handler: Handler? = null
    private var camera: CameraDevice? = null
    private var session: CameraCaptureSession? = null
    private var reader: ImageReader? = null
    private var request: CaptureRequest.Builder? = null
    private var previewSurface: Surface? = null
    private var surfaceTexture: SurfaceTexture? = null
    private var cameraId: String? = null
    private var sensorOrientation = 90
    private var lensFacing = CameraCharacteristics.LENS_FACING_BACK
    private var previewSize = Size(1280, 720)
    private var analysisSize = Size(1280, 720)
    private var hasFlash = false
    private var afMode = CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
    private var torch = false
    private var started = false
    private var released = false

    fun start() {
        if (started || released) return
        started = true
        val m = manager
        if (m == null) { fail(L("当前设备没有可用的摄像头")); return }
        if (!textureView.isAvailable) return
        thread = HandlerThread("qf-qr-camera").also { it.start() }
        handler = Handler(thread!!.looper)
        // TextureView 的方法在 UI 线程取，createSession 在相机线程只使用缓存的 SurfaceTexture。
        surfaceTexture = textureView.surfaceTexture
        if (surfaceTexture == null) { fail(L("摄像头预览还没有准备好")); return }
        try {
            val ids = m.cameraIdList
            val id = ids.firstOrNull {
                m.getCameraCharacteristics(it).get(CameraCharacteristics.LENS_FACING) == CameraCharacteristics.LENS_FACING_BACK
            } ?: ids.firstOrNull()
            if (id == null) { fail(L("当前设备没有可用的摄像头")); return }
            cameraId = id
            val chars = m.getCameraCharacteristics(id)
            sensorOrientation = chars.get(CameraCharacteristics.SENSOR_ORIENTATION) ?: 90
            lensFacing = chars.get(CameraCharacteristics.LENS_FACING) ?: CameraCharacteristics.LENS_FACING_BACK
            hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
            val afModes = chars.get(CameraCharacteristics.CONTROL_AF_AVAILABLE_MODES)
            afMode = when {
                afModes?.contains(CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE) == true ->
                    CaptureRequest.CONTROL_AF_MODE_CONTINUOUS_PICTURE
                afModes?.contains(CaptureRequest.CONTROL_AF_MODE_AUTO) == true -> CaptureRequest.CONTROL_AF_MODE_AUTO
                else -> CaptureRequest.CONTROL_AF_MODE_OFF
            }
            val map = chars.get(CameraCharacteristics.SCALER_STREAM_CONFIGURATION_MAP)
            // 扫码只需要清楚看到二维码，1080p 预览在低端/低光设备上容易掉帧，
            // 降到 720p 让预览跟随手机移动更及时；分析帧也控制在 720p。
            previewSize = chooseSize(map?.getOutputSizes(SurfaceTexture::class.java), 1280, 720)
            analysisSize = chooseSize(map?.getOutputSizes(ImageFormat.YUV_420_888), 1280, 720)
            m.openCamera(id, deviceCallback, handler)
        } catch (e: Exception) {
            fail(L("无法打开摄像头：%s").format(e.message ?: ""))
        }
    }

    fun setTorch(on: Boolean): Boolean {
        if (!hasFlash) return false
        val id = cameraId ?: return false
        // 关键：不能只改 UI 状态。部分机型在 capture session 正在预览时
        // 直接 setTorchMode 会抛 CAMERA_IN_USE，必须如实告诉界面失败，
        // 不能把黄色按钮当成“灯已经亮了”。
        val managerOk = try {
            manager?.setTorchMode(id, on)
            true
        } catch (_: Exception) {
            false
        }
        torch = on
        // 同时把请求里的 FLASH_MODE 改掉，兼容只认 capture request 的机型。
        handler?.post { updateRepeating() }
        return managerOk || request != null
    }

    fun applyTransform() {
        if (textureView.width == 0 || textureView.height == 0) return
        val rotation = try {
            // TextureView 自己所在显示器的旋转最准；defaultDisplay 在分屏/副屏上可能不是当前屏幕。
            textureView.display?.rotation ?: @Suppress("DEPRECATION")
            (context.getSystemService(Context.WINDOW_SERVICE) as WindowManager).defaultDisplay.rotation
        } catch (_: Exception) { Surface.ROTATION_0 }
        val displayDegrees = when (rotation) {
            Surface.ROTATION_90 -> 90
            Surface.ROTATION_180 -> 180
            Surface.ROTATION_270 -> 270
            else -> 0
        }
        var relative = if (lensFacing == CameraCharacteristics.LENS_FACING_FRONT) {
            (sensorOrientation + displayDegrees) % 360
        } else {
            (sensorOrientation - displayDegrees + 360) % 360
        }
        // 扫码页强制竖屏时，个别机型在锁定方向后的头几帧仍报告横屏 display.rotation，
        // 会把竖着拍的画面直接铺成“横着/斜着”。只要 TextureView 是竖的，
        // 就保证传感器内容也转成竖向，和系统相机所见一致。
        if (textureView.height >= textureView.width && relative % 180 == 0) {
            relative = (relative + 90) % 360
        }
        val matrix = Matrix()
        val vw = textureView.width.toFloat()
        val vh = textureView.height.toFloat()
        val cx = vw / 2f
        val cy = vh / 2f
        // 传感器输出先按实际比例旋转，再以“填满整个 TextureView”为目标做中心裁切。
        // 不能只旋转不缩放：那会在竖屏留下上下黑边，镜头位置也会和系统相机不一致。
        val rotated = relative % 180 != 0
        val contentW = if (rotated) previewSize.height.toFloat() else previewSize.width.toFloat()
        val contentH = if (rotated) previewSize.width.toFloat() else previewSize.height.toFloat()
        // 先旋转到“人眼看到的方向”，再以中心为锚点等比放大填满整屏。
        // 顺序反过来在部分机型上会出现预览被拉斜/横向铺开的观感。
        if (relative != 0) matrix.setRotate(relative.toFloat(), cx, cy)
        if (contentW > 0f && contentH > 0f && vw > 0f && vh > 0f) {
            val scale = maxOf(vw / contentW, vh / contentH)
            matrix.postScale(scale, scale, cx, cy)
        }
        if (lensFacing == CameraCharacteristics.LENS_FACING_FRONT) matrix.postScale(-1f, 1f, cx, cy)
        textureView.setTransform(matrix)
        textureView.invalidate()
    }

    fun release() {
        if (released) return
        released = true
        // 先无条件尝试关灯，再关相机会话。只依赖 camera.close() 时，
        // 有些机型的闪光灯会残留到下一次扫描。
        try { cameraId?.let { manager?.setTorchMode(it, false) } } catch (_: Exception) { }
        try { session?.stopRepeating() } catch (_: Exception) { }
        try { session?.close() } catch (_: Exception) { }
        try { camera?.close() } catch (_: Exception) { }
        try { reader?.close() } catch (_: Exception) { }
        try { previewSurface?.release() } catch (_: Exception) { }
        session = null
        camera = null
        reader = null
        previewSurface = null
        surfaceTexture = null
        request = null
        try { thread?.quitSafely() } catch (_: Exception) { }
        thread = null
        handler = null
        try { decoder.shutdownNow() } catch (_: Exception) { }
    }

    private val deviceCallback = object : CameraDevice.StateCallback() {
        override fun onOpened(device: CameraDevice) {
            if (released) { device.close(); return }
            camera = device
            createSession()
        }

        override fun onDisconnected(device: CameraDevice) {
            device.close()
            if (!released) fail(L("摄像头已断开，请重新扫描"))
        }

        override fun onError(device: CameraDevice, error: Int) {
            device.close()
            if (!released) fail(L("摄像头打开失败（错误 %d）").format(error))
        }
    }

    private fun createSession() {
        val device = camera ?: return
        val texture = surfaceTexture ?: return
        try {
            texture.setDefaultBufferSize(previewSize.width, previewSize.height)
            val surface = Surface(texture)
            previewSurface = surface
            val r = ImageReader.newInstance(analysisSize.width, analysisSize.height, ImageFormat.YUV_420_888, 2)
            reader = r
            r.setOnImageAvailableListener({ ir -> onFrame(ir) }, handler)
            device.createCaptureSession(listOf(surface, r.surface), object : CameraCaptureSession.StateCallback() {
                override fun onConfigured(s: CameraCaptureSession) {
                    if (released) { s.close(); return }
                    session = s
                    request = try {
                        device.createCaptureRequest(CameraDevice.TEMPLATE_PREVIEW).apply {
                            addTarget(surface)
                            addTarget(r.surface)
                            set(CaptureRequest.CONTROL_AF_MODE, afMode)
                            set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
                            try {
                                val ranges = charsFor(cameraId)?.get(CameraCharacteristics.CONTROL_AE_AVAILABLE_TARGET_FPS_RANGES)
                                val preferred = ranges?.filter { it.upper >= 30 && it.lower <= 30 }?.minByOrNull { it.upper - it.lower }
                                if (preferred != null) set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, preferred)
                                else set(CaptureRequest.CONTROL_AE_TARGET_FPS_RANGE, Range(15, 30))
                            } catch (_: Exception) { }
                        }
                    } catch (_: Exception) { null }
                    mainHandler.post { applyTransform() }
                    updateRepeating()
                }

                override fun onConfigureFailed(s: CameraCaptureSession) {
                    if (!released) fail(L("摄像头预览配置失败，请重新扫描"))
                }
            }, handler)
        } catch (e: Exception) {
            fail(L("摄像头初始化失败：%s").format(e.message ?: ""))
        }
    }

    private fun updateRepeating() {
        val s = session ?: return
        val r = request ?: return
        try {
            r.set(CaptureRequest.CONTROL_AE_MODE, CaptureRequest.CONTROL_AE_MODE_ON)
            r.set(CaptureRequest.FLASH_MODE, if (torch) CaptureRequest.FLASH_MODE_TORCH else CaptureRequest.FLASH_MODE_OFF)
            s.setRepeatingRequest(r.build(), null, handler)
        } catch (_: Exception) { }
    }

    private fun onFrame(ir: ImageReader) {
        val image = try { ir.acquireLatestImage() } catch (_: Exception) { null } ?: return
        if (delivered.get()) { image.close(); return }
        val now = SystemClock.elapsedRealtime()
        if (now - lastDecodeAt < 180L) { image.close(); return }
        if (!decoding.compareAndSet(false, true)) { image.close(); return }
        lastDecodeAt = now
        val plane = image.planes[0]
        val w = image.width
        val h = image.height
        // 绝对不能在相机回调线程里跑 ZXing：解码一慢，预览帧就被阻塞，
        // 表现就是手机动了画面像幻灯片。这里只复制 Y 平面，解码丢到独立线程。
        val data = yuvPlane(plane.buffer, plane.rowStride, plane.pixelStride, w, h)
        image.close()
        if (data == null) { decoding.set(false); return }
        try {
            decoder.execute {
                try {
                    if (!delivered.get() && !released) {
                        val text = QrTools.decodeYuv(data, w, h, allowPure = false)
                        if (text != null && delivered.compareAndSet(false, true)) {
                            try { session?.stopRepeating() } catch (_: Exception) { }
                            mainHandler.post { if (!released) onText(text) }
                        }
                    }
                } catch (_: Exception) {
                } finally {
                    decoding.set(false)
                }
            }
        } catch (_: Exception) {
            decoding.set(false)
        }
    }

    private fun charsFor(id: String?): CameraCharacteristics? = try {
        id?.let { manager?.getCameraCharacteristics(it) }
    } catch (_: Exception) { null }

    private fun yuvPlane(buffer: java.nio.ByteBuffer, rowStride: Int, pixelStride: Int, w: Int, h: Int): ByteArray? {
        if (w <= 0 || h <= 0 || rowStride <= 0) return null
        // 解码是异步的，不能复用同一块 ByteArray；否则下一帧会覆盖上一帧的数据。
        val out = ByteArray(w * h)
        return try {
            if (pixelStride == 1 && rowStride == w) {
                buffer.rewind()
                buffer.get(out, 0, w * h)
            } else {
                val row = ByteArray(rowStride)
                for (y in 0 until h) {
                    val pos = y * rowStride
                    if (pos >= buffer.limit()) break
                    buffer.position(pos)
                    val len = minOf(rowStride, buffer.limit() - pos)
                    buffer.get(row, 0, len)
                    System.arraycopy(row, 0, out, y * w, minOf(w, len))
                }
            }
            out
        } catch (_: Exception) { null }
    }

    private fun chooseSize(sizes: Array<Size>?, maxW: Int, maxH: Int): Size {
        if (sizes.isNullOrEmpty()) return Size(1280, 720)
        val fit = sizes.filter { it.width <= maxW && it.height <= maxH }
        // 预览框固定为 9:16，优先选择 16:9 的传感器输出，避免画面被拉伸。
        val wide = fit.filter { kotlin.math.abs(it.width.toFloat() / it.height - 16f / 9f) < 0.08f }
        return (wide.ifEmpty { fit }).maxByOrNull { it.width * it.height }
            ?: sizes.minByOrNull { it.width * it.height }
            ?: Size(1280, 720)
    }

    private fun fail(message: String) {
        if (released) return
        mainHandler.post { if (!released) onError(message) }
    }
}
