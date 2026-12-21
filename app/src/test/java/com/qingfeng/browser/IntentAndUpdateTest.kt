package com.qingfeng.browser

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.qingfeng.browser.browser.resolveExternal
import com.qingfeng.browser.features.update.UpdateChecker
import com.qingfeng.browser.features.update.UpdateInfo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class IntentAndUpdateTest {
    @Test fun intentUriKeepsPackageAndScheme() {
        val raw = "intent://item.taobao.com/item.htm?id=1#Intent;scheme=https;package=com.taobao.taobao;end"
        val i = Intent.parseUri(raw, Intent.URI_INTENT_SCHEME)
        val req = resolveExternal(i, raw)
        assertEquals("com.taobao.taobao", req.intent?.`package`)
        assertEquals("https", req.intent?.scheme)
    }

    @Test fun aboutDoesNotOfferSameVersionAsUpdate() {
        val same = UpdateInfo("v1.0.5", "1.0.5", "", "", 0, "")
        assertFalse(UpdateChecker.isNewer(same))
        val currentName = UpdateChecker.currentVersion()
        val current = UpdateInfo("v$currentName", currentName, "", "", 0, "")
        assertFalse(UpdateChecker.isNewer(current))
        // 与实际版本号无关，固定用一个更大的主版本验证“新版本”判断。
        val newer = UpdateInfo("v2.0.0", "2.0.0", "", "", 0, "")
        assertTrue(UpdateChecker.isNewer(newer))
    }
}
