package com.qingfeng.browser

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import com.qingfeng.browser.core.SearchEngine
import com.qingfeng.browser.core.Settings
import com.qingfeng.browser.core.SettingsStore
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner

@RunWith(RobolectricTestRunner::class)
class SettingsPersistenceTest {
    private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }

    private fun save(ctx: Context, settings: Settings, migrated: Boolean) {
        ctx.getSharedPreferences("settings", Context.MODE_PRIVATE).edit().clear()
            .putString("json", json.encodeToString(Settings.serializer(), settings))
            .putBoolean("settingsMigration107", migrated)
            .commit()
    }

    /** 用户删掉内置搜索引擎后，重启不能把 Yandex/Naver 之类自动补回来。 */
    @Test
    fun deletedBuiltInSearchEngineStaysDeleted() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val onlyBing = Settings(
            searchEngines = listOf(SearchEngine.BING),
            defaultEngine = "bing",
            defaultEngineCustomized = true,
        )
        save(ctx, onlyBing, migrated = true)
        SettingsStore.init(ctx)

        val loaded = SettingsStore.settings.value
        assertEquals(listOf("bing"), loaded.searchEngines.map { it.key })
        assertEquals("bing", loaded.effectiveDefaultEngineKey())
        assertTrue(loaded.defaultEngineCustomized)
    }

    /** 旧版迁移只执行一次，不能每次启动把用户主动选择重新标成“跟随地区”。 */
    @Test
    fun explicitDefaultEngineSurvivesRestart() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        save(
            ctx,
            Settings(defaultEngine = "baidu", defaultEngineCustomized = true),
            migrated = true,
        )
        SettingsStore.init(ctx)

        val loaded = SettingsStore.settings.value
        assertTrue(loaded.defaultEngineCustomized)
        assertEquals("baidu", loaded.effectiveDefaultEngineKey())
    }

    /** 1.1.7 新增隐私开关：旧配置没有这些字段时必须用默认值，不能变成关闭。 */
    @Test
    fun newPrivacySwitchesDefaultOnForOldConfig() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val prefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        prefs.edit().clear()
            .putString("json", """{"themeMode":"dark"}""")
            .putBoolean("settingsMigration107", true)
            .commit()
        SettingsStore.init(ctx)

        val loaded = SettingsStore.settings.value
        assertEquals("dark", loaded.themeMode)
        assertTrue(loaded.formDraft)
        assertTrue(loaded.clipboardPrompt)
        assertTrue(loaded.webrtcEnabled)
        assertEquals(false, loaded.blockWebSocket)
        assertEquals(false, loaded.keepScreenOn)
    }

    /** 1.1.7 新增开关的关闭值必须能落盘并在重启后恢复。 */
    @Test
    fun newPrivacySwitchesPersistOffValues() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        save(
            ctx,
            Settings(
                formDraft = false,
                clipboardPrompt = false,
                webrtcEnabled = false,
                blockWebSocket = true,
                keepScreenOn = true,
            ),
            migrated = true,
        )
        SettingsStore.init(ctx)

        val loaded = SettingsStore.settings.value
        assertEquals(false, loaded.formDraft)
        assertEquals(false, loaded.clipboardPrompt)
        assertEquals(false, loaded.webrtcEnabled)
        assertEquals(true, loaded.blockWebSocket)
        assertEquals(true, loaded.keepScreenOn)
    }

    /** 旧布局迁移不能再覆盖用户已经保存的地址栏/搜索框位置。 */
    @Test
    fun savedLayoutIsNotOverwrittenByLegacyMigration() {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        val ctxPrefs = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
        save(
            ctx,
            Settings(addressBarPosition = "top", homeSearchBoxPosition = "center"),
            migrated = true,
        )
        ctxPrefs.edit().putBoolean("layoutV2Migrated", false).commit()
        SettingsStore.init(ctx)

        val loaded = SettingsStore.settings.value
        assertEquals("top", loaded.addressBarPosition)
        assertEquals("center", loaded.homeSearchBoxPosition)
    }
}
