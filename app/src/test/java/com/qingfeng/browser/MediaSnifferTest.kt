package com.qingfeng.browser

import com.qingfeng.browser.browser.MediaSniffer
import com.qingfeng.browser.browser.VideoSniffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MediaSnifferTest {
    @Test
    fun recognisesMediaByExtensionAndQuery() {
        assertTrue(MediaSniffer.isMedia("https://cdn.example.com/a/video.mp4?token=1"))
        assertTrue(MediaSniffer.isMedia("https://cdn.example.com/live/index.m3u8"))
        assertTrue(MediaSniffer.isMedia("https://cdn.example.com/audio/song.m4a"))
        assertTrue(MediaSniffer.isMedia("https://api.example.com/media?id=7&format=mp4"))
        assertFalse(MediaSniffer.isMedia("https://cdn.example.com/img/cover.jpg"))
        assertFalse(MediaSniffer.isMedia("https://cdn.example.com/app.js"))
    }

    @Test
    fun recognisesMediaByRequestHeaders() {
        assertTrue(MediaSniffer.isMedia("https://api.example.com/no-extension", mapOf("Accept" to "video/mp4,*/*")))
        assertTrue(MediaSniffer.isMedia("https://api.example.com/no-extension", mapOf("Sec-Fetch-Dest" to "audio")))
        assertFalse(MediaSniffer.isMedia("https://api.example.com/no-extension", mapOf("Accept" to "application/json")))
    }

    @Test
    fun labelsHlsDashAndAudio() {
        assertEquals("hls", VideoSniffer.kindOf("https://x/y.m3u8"))
        assertEquals("dash", VideoSniffer.kindOf("https://x/y.mpd"))
        assertEquals("audio", VideoSniffer.kindOf("https://x/y.m4a"))
        assertEquals("video", VideoSniffer.kindOf("https://x/y.mp4"))
    }

}
