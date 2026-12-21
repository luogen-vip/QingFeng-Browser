package com.qingfeng.browser.festival

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager

/**
 * 桌面图标跟随节日：通过 activity-alias 切换。
 * 默认入口 LauncherDefault 始终保留一个可用的 launcher 组件，避免出现“应用图标消失”。
 */
object HolidayIconSync {
    private val names = mapOf(
        "default" to "Default",
        FestivalVisual.SPRING.key to "Spring",
        FestivalVisual.DRAGON.key to "Dragon",
        FestivalVisual.MOON.key to "Moon",
        FestivalVisual.NATIONAL.key to "National",
        FestivalVisual.NEWYEAR.key to "Newyear",
        FestivalVisual.CHRISTMAS.key to "Christmas",
    )

    fun apply(ctx: Context) {
        try {
            val pm = ctx.packageManager
            val active = FestivalState.active.value
            val wanted = active?.festival?.visual?.key?.takeIf { names.containsKey(it) } ?: "default"
            // 桌面应用名称跟随 App 内语言：中文沿用 1.0.6 的 Launcher* 组件名，
            // 保证覆盖安装后桌面图标不消失；英文及其他语言包用新增的 LauncherEn* 组件。
            val langSuffix = if (com.qingfeng.browser.core.Strings.lang.value == "zh") "" else "En"
            val saved = ctx.getSharedPreferences("festival_icon", Context.MODE_PRIVATE)
            val keyNow = "$wanted-$langSuffix"
            if (saved.getString("current", "") == keyNow) return
            // 先只启用目标入口，确认生效后再关闭其它，避免中途失败导致桌面没有图标。
            val aliasPkg = if (ctx.packageName.endsWith(".debug")) ctx.packageName else "com.qingfeng.browser"
            val target = "Launcher$langSuffix" + (names[wanted] ?: names.getValue("default"))
            val targetComp = ComponentName(ctx.packageName, "$aliasPkg.$target")
            pm.setComponentEnabledSetting(
                targetComp,
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED,
                PackageManager.DONT_KILL_APP
            )
            if (pm.getComponentEnabledSetting(targetComp) != PackageManager.COMPONENT_ENABLED_STATE_ENABLED) return
            names.forEach outer@{ (key, cls) ->
                listOf("", "En").forEach inner@{ suffix ->
                if ("$key-$suffix" == keyNow) return@inner
                val comp = ComponentName(ctx.packageName, "$aliasPkg.Launcher$suffix$cls")
                try {
                    pm.setComponentEnabledSetting(
                        comp,
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
                        PackageManager.DONT_KILL_APP
                    )
                } catch (_: Exception) { }
                }
            }
            saved.edit().putString("current", keyNow).apply()
        } catch (_: Exception) { }
    }
}
