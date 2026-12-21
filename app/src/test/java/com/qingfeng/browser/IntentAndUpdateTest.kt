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
        val current = UpdateInfo("v1.0.8", "1.0.8", "", "", 0, "")
        assertFalse(UpdateChecker.isNewer(current))
        val newer = UpdateInfo("v1.0.9", "1.0.9", "", "", 0, "")
        assertTrue(UpdateChecker.isNewer(newer))
    }
}
