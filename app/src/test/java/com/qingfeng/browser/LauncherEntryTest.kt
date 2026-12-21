package com.qingfeng.browser

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.annotation.Config

/** 桌面入口由 activity-alias 提供，单独用单测守住“安装后没有图标”的回归。 */
@RunWith(AndroidJUnit4::class)
@Config(sdk = [34])
class LauncherEntryTest {
    @Test fun hasLauncherActivity() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(ctx.packageName)
        val list = ctx.packageManager.queryIntentActivities(intent, PackageManager.MATCH_ALL)
        assertTrue("launcher entries = ${list.map { it.activityInfo.name }}", list.isNotEmpty())
    }
}
