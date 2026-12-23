package com.qingfeng.browser.features.packer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.util.zip.ZipFile

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PackEngineTest {
    @Test
    fun siteNameNeverUsesWwwPrefix() {
        assertEquals("Douyin", PackEngine.siteName("https://www.douyin.com/"))
        assertEquals("Example", PackEngine.siteName("https://m.example.com/"))
        assertEquals("网页应用", PackEngine.siteName(""))
    }

    @Test
    fun validateSupportsLocalHtmlAndZipModes() {
        val base = PackEngine.defaultConfig("", "本地网页").copy(
            appName = "本地网页",
            packageName = "com.qingfeng.test.local",
        )
        PackEngine.validate(base.copy(sourceMode = "html", localHtml = "<h1>你好</h1>"))
        PackEngine.validate(base.copy(sourceMode = "zip", localZipPath = File("/tmp/not-there.zip").absolutePath)
            .let { it.copy(localZipPath = File("/tmp/qf-pack-test.zip").apply { writeText("x") }.absolutePath) })
        var htmlError = ""
        runCatching { PackEngine.validate(base.copy(sourceMode = "html", localHtml = " ")) }
            .onFailure { htmlError = it.message.orEmpty() }
        assertTrue(htmlError.contains("HTML"))
        var zipError = ""
        runCatching { PackEngine.validate(base.copy(sourceMode = "zip", localZipPath = "/tmp/qf-no-such.zip")) }
            .onFailure { zipError = it.message.orEmpty() }
        assertTrue(zipError.contains("ZIP"))
        var urlError = ""
        runCatching { PackEngine.validate(base.copy(sourceMode = "url", url = "example.com")) }
            .onFailure { urlError = it.message.orEmpty() }
        assertTrue(urlError.contains("http"))
    }

    @Test
    fun fullBuildEndToEnd() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        PackStore.init(ctx)
        val cfg = PackEngine.defaultConfig("https://example.com/", "Example")
            .copy(
                appName = "引擎测试",
                packageName = "com.qingfeng.test.engine",
                iconAuto = false,
                buildType = "release",
                permissions = PackPermissions.defaultSelected(),
            )
        val record = PackStore.create(cfg)
        val built = PackEngine.build(ctx, record) { }
        val f = File(built.apkPath)
        assertTrue("APK 不存在", f.exists())
        assertTrue("APK 太小", f.length() > 100_000)
        assertTrue(built.sha256.length == 64)
        assertTrue(built.status == "built")
        val info = ctx.packageManager.getPackageArchiveInfo(f.absolutePath, 0)
        assertTrue("系统无法解析 APK", info != null)
        assertEquals("引擎测试", info!!.applicationInfo?.loadLabel(ctx.packageManager)?.toString())
        assertTrue("清单没有写入图标", (info.applicationInfo?.icon ?: 0) != 0)
        // 把生成物复制到固定路径，方便外部 aapt2 检查
        f.copyTo(File("/tmp/qf-engine-output.apk"), overwrite = true)
        Unit
    }

    @Test
    fun buildWithSplashAndWidget() = runBlocking {
        val ctx = RuntimeEnvironment.getApplication()
        PackStore.init(ctx)
        val splashFile = File(ctx.cacheDir, "qf-splash-test.png")
        val bmp = Bitmap.createBitmap(1080, 1920, Bitmap.Config.ARGB_8888)
        Canvas(bmp).drawColor(Color.rgb(20, 40, 90))
        splashFile.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 90, it) }
        val cfg = PackEngine.defaultConfig("https://example.com/", "启动图测试")
            .copy(
                appName = "启动图测试",
                packageName = "com.qingfeng.test.splash",
                iconAuto = false,
                splashPath = splashFile.absolutePath,
                navColor = "#101828",
                widget = true,
                buildType = "release",
                permissions = PackPermissions.defaultSelected(),
            )
        val record = PackStore.create(cfg)
        val built = PackEngine.build(ctx, record) { }
        ZipFile(File(built.apkPath)).use { zip ->
            assertTrue("缺少启动图", zip.getEntry("assets/qf/splash.png") != null)
            assertTrue("缺少小组件布局", zip.getEntry("res/layout/qf_widget.xml") != null)
            val cfgText = zip.getInputStream(zip.getEntry("assets/qf/config.json")).use {
                it.readBytes().toString(Charsets.UTF_8)
            }
            assertTrue(cfgText.contains("#101828"))
            assertTrue(cfgText.contains("\"widget\":true"))
        }
        Unit
    }
}