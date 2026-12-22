package com.qingfeng.browser.features.packer

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PackerManifestTest {

    @Test
    fun loadJksWithSeparateKeyPassword() {
        val key = PackerKeystore.load(
            File("src/test/resources/qf-test.jks"),
            "storepass",
            "mykey",
            "keypass",
        )
        assertEquals("mykey", key.alias)
        assertTrue(key.certSha256.length == 64)
        assertTrue(key.chain.isNotEmpty())
    }

    @Test
    fun buildSignedApkWithGeneratedManifest() {
        val template = File("src/main/assets/packer/template.apk")
        assertTrue("模板不存在", template.exists())
        val cfg = PackConfig(
            url = "https://example.com/",
            appName = "测试网页应用",
            packageName = "com.qingfeng.test.webapp",
            versionCode = 1,
            versionName = "1.0",
            buildType = "release",
            permissions = PackPermissions.defaultSelected(),
        )
        val manifest = PackManifest.build(cfg, PackManifest.Meta())
        val unsigned = File("/tmp/qf-test-unsigned.apk")
        unsigned.delete()
        val cfgJson = """{"appName":"测试网页应用","startUrl":"https://example.com/","bottomNav":[{"label":"主页","url":"https://example.com/"}],"permissions":[]}"""
        ApkZip.repack(
            template,
            unsigned,
            mapOf(
                "AndroidManifest.xml" to manifest,
                "assets/qf/config.json" to cfgJson.toByteArray(),
            ),
            emptyMap(),
        )
        assertTrue(unsigned.length() > 100_000)

        val key = PackerKeystore.load(
            File("src/main/assets/packer/keys/default.p12"),
            "qf-default-2026",
            "qf-default",
            "qf-default-2026",
        )
        val signed = File("/tmp/qf-test-signed.apk")
        signed.delete()
        val result = PackerSigner.sign(unsigned, signed, key)
        assertTrue("签名校验失败", result.verified)
        assertTrue(result.v2 || result.v3)
        assertEquals(key.certSha256, result.certSha256)
        assertTrue(signed.length() > 100_000)
    }
}
