package com.qingfeng.browser.festival

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * 桌面图标跟随节日：通过 activity-alias 切换。
 * 默认入口 LauncherDefault 始终保留一个可用的 launcher 组件，避免出现“应用图标消失”。
 */
object HolidayIconSync {
    private val aliases = mapOf(
        "default" to "LauncherDefault",
        FestivalVisual.SPRING.key to "LauncherSpring",
        FestivalVisual.DRAGON.key to "LauncherDragon",
        FestivalVisual.MOON.key to "LauncherMoon",
        FestivalVisual.NATIONAL.key to "LauncherNational",
        FestivalVisual.NEWYEAR.key to "LauncherNewyear",
        FestivalVisual.CHRISTMAS.key to "LauncherChristmas",
    )

    fun apply(ctx: Context) {
        try {
            val pm = ctx.packageManager
            val active = FestivalState.active.value
            val wanted = active?.festival?.visual?.key?.takeIf { aliases.containsKey(it) } ?: "default"
            val saved = ctx.getSharedPreferences("festival_icon", Context.MODE_PRIVATE)
            if (saved.getString("current", "") == wanted) return
            // 先只启用目标入口，确认生效后再关闭其它，避免中途失败导致桌面没有图标。
            val aliasPkg = if (ctx.packageName.endsWith(".debug")) ctx.packageName else "com.qingfeng.browser"
            val target = aliases[wanted] ?: aliases.getValue("default")
            val targetComp = ComponentName(ctx.packageName, "$aliasPkg.$target")
            pm.setComponentEnabledSetting(
                targetComp,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            if (pm.getComponentEnabledSetting(targetComp) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return
            aliases.forEach { (key, cls) ->
                if (key == wanted) return@forEach
                val comp = ComponentName(ctx.packageName, "$aliasPkg.$cls")
                try {
                    pm.setComponentEnabledSetting(
                        comp,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                } catch (_: Exception) { }
            }
            saved.edit().putString("current", wanted).apply()
        } catch (_: Exception) { }
    }
}
