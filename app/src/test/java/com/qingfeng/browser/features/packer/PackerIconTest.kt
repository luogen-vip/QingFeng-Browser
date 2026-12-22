package com.qingfeng.browser.features.packer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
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
class PackerIconTest {

    @Test
    fun builtInReleaseAndDebugKeysLoad() {
        val ctx = RuntimeEnvironment.getApplication()
        val release = PackerKeystore.default(ctx, false)
        val debug = PackerKeystore.default(ctx, true)
        assertEquals(PackerKeystore.DEFAULT_ALIAS, release.alias)
        assertEquals(PackerKeystore.DEBUG_ALIAS, debug.alias)
        assertTrue(release.certSha256.length == 64)
        assertTrue(debug.certSha256.length == 64)
        assertTrue(release.privateKey.algorithm.isNotBlank())
    }

    @Test
    fun replaceAllIconResourcesAndSign() {
        val template = File("src/main/assets/packer/template.apk")
        val icon = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888)
        Canvas(icon).drawColor(Color.rgb(30, 120, 255))
        val files = PackerIcons.replacements(template, icon, "#2F6BFF")
        assertEquals(7, files.size)
        assertTrue(files.keys.any { it.endsWith("qf_ic_bg.png") })
        assertTrue(files.keys.any { it.endsWith("qf_ic_fg.png") })
        assertEquals(5, files.keys.count { it.endsWith("ic_launcher.png") })

        val cfg = PackConfig(
            url = "https://example.com/",
            appName = "图标测试",
            packageName = "com.qingfeng.test.iconapp",
            buildType = "release",
            permissions = PackPermissions.defaultSelected(),
        )
        val replacements = files.toMutableMap()
        replacements["AndroidManifest.xml"] = PackManifest.build(cfg, PackManifest.Meta())
        replacements["assets/qf/config.json"] = "{\"appName\":\"图标测试\"}".toByteArray()
        val unsigned = File("/tmp/qf-icon-unsigned.apk").apply { delete() }
        ApkZip.repack(template, unsigned, replacements, emptyMap())
        ZipFile(unsigned).use { zip ->
            for (k in files.keys) {
                assertTrue("缺少 $k", zip.getEntry(k) != null)
                val bytes = zip.getInputStream(zip.getEntry(k)).use { it.readBytes() }
                assertTrue(bytes.size > 200)
            }
        }
        val key = PackerKeystore.load(
            File("src/main/assets/packer/keys/default.p12"),
            PackerKeystore.DEFAULT_PASS,
            PackerKeystore.DEFAULT_ALIAS,
            PackerKeystore.DEFAULT_PASS,
        )
        val out = File("/tmp/qf-icon-signed.apk").apply { delete() }
        val r = PackerSigner.sign(unsigned, out, key)
        assertTrue(r.verified)
        assertTrue(out.length() > 100_000)
    }
}
