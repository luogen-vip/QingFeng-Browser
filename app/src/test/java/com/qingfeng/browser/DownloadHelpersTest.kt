package com.qingfeng.browser

import com.qingfeng.browser.features.downloads.Downloads
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DownloadHelpersTest {
    @Test
    fun mediaMimeNeverFallsBackToBin() {
        assertEquals("video/mp4", Downloads.mediaMime("https://cdn.example.com/play?id=1"))
        assertEquals("video/webm", Downloads.mediaMime("https://cdn.example.com/a.webm"))
        assertEquals("application/vnd.apple.mpegurl", Downloads.mediaMime("https://cdn.example.com/a.m3u8"))
        assertEquals("audio/mpeg", Downloads.mediaMime("https://cdn.example.com/audio", audio = true))
    }

    @Test
    fun githubMirrorsOnlyForGithubUrls() {
        val mirrors = Downloads.githubMirrors("https://github.com/luogen-vip/QingFeng-Browser/releases/download/v1/app.apk")
        assertTrue(mirrors.size >= 3)
        assertTrue(mirrors.all { it.contains("github.com/") })
        assertTrue(Downloads.githubMirrors("https://example.com/app.apk").isEmpty())
        assertTrue(Downloads.githubMirrors("https://raw.githubusercontent.com/a/b/main/c.txt").isNotEmpty())
    }
}
