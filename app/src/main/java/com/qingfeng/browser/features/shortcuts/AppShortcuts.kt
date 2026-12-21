package com.qingfeng.browser.features.shortcuts

import android.content.Context
import android.content.Intent
import android.content.pm.ShortcutInfo
import android.content.pm.ShortcutManager
import android.graphics.drawable.Icon
import android.os.Build
import androidx.annotation.RequiresApi
import com.qingfeng.browser.MainActivity
import com.qingfeng.browser.R
import com.qingfeng.browser.core.L

/**
 * 桌面动态快捷方式。受启动器限制，Android 一般最多显示 4-5 个；
 * 这里按使用频率保留下载、书签、历史、无痕、搜索五项。
 */
object AppShortcuts {
    const val EXTRA_SHORTCUT = "qf_shortcut"
    const val KEY_DOWNLOADS = "downloads"
    const val KEY_BOOKMARKS = "bookmarks"
    const val KEY_HISTORY = "history"
    const val KEY_INCOGNITO = "incognito"
    const val KEY_SEARCH = "search"

    fun refresh(ctx: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N_MR1) return
        try { install(ctx) } catch (_: Throwable) { }
    }

    @RequiresApi(Build.VERSION_CODES.N_MR1)
    private fun install(ctx: Context) {
        val sm = ctx.getSystemService(ShortcutManager::class.java) ?: return
        val icon = Icon.createWithResource(ctx, R.mipmap.ic_launcher)
        fun item(id: String, label: String, iconRes: Int, key: String): ShortcutInfo {
            val intent = Intent(ctx, MainActivity::class.java).apply {
                action = Intent.ACTION_MAIN
                addCategory(Intent.CATEGORY_LAUNCHER)
                putExtra(EXTRA_SHORTCUT, key)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            }
            return ShortcutInfo.Builder(ctx, id)
                .setShortLabel(label)
                .setLongLabel(label)
                .setIcon(if (iconRes != 0) Icon.createWithResource(ctx, iconRes) else icon)
                .setIntent(intent)
                .setRank(0)
                .build()
        }
        val list = listOf(
            item("qf_downloads", L("下载管理"), android.R.drawable.stat_sys_download_done, KEY_DOWNLOADS),
            item("qf_bookmarks", L("书签"), android.R.drawable.ic_menu_myplaces, KEY_BOOKMARKS),
            item("qf_history", L("历史记录"), android.R.drawable.ic_menu_recent_history, KEY_HISTORY),
            item("qf_search", L("搜索或输入网址"), android.R.drawable.ic_menu_search, KEY_SEARCH),
            item("qf_incognito", L("无痕模式"), android.R.drawable.ic_menu_view, KEY_INCOGNITO),
        )
        // 每次重新设置，保证顺序和文案跟随语言设置变化；不同启动器上限可能只有 4 个。
        sm.dynamicShortcuts = list.take(sm.maxShortcutCountPerActivity.coerceAtLeast(1))
    }
}
