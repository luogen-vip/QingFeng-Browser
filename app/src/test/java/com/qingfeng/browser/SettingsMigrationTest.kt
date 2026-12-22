package com.qingfeng.browser

import com.qingfeng.browser.core.SearchEngine
import com.qingfeng.browser.core.Settings
import com.qingfeng.browser.core.migrateSettings107
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** 防止“删掉的预设搜索引擎在杀进程/升级后又回来”。 */
class SettingsMigrationTest {

    @Test
    fun deletedPresetEnginesAreNeverAddedBack() {
        val saved = Settings(
            searchEngines = listOf(SearchEngine.BAIDU, SearchEngine.BING, SearchEngine.DUCK, SearchEngine.GOOGLE),
            defaultEngine = "baidu",
            defaultEngineCustomized = true,
        )
        val migrated = migrateSettings107(saved, hasStored = true, alreadyDone = false)
        assertEquals(4, migrated.searchEngines.size)
        assertTrue(migrated.searchEngines.none { it.key == "yandex" || it.key == "naver" })
        assertTrue(migrated.defaultEngineCustomized)
    }

    @Test
    fun upgradingKeepsBaiduAsTheUserHadIt() {
        val saved = Settings(defaultEngine = "baidu", defaultEngineCustomized = false)
        val migrated = migrateSettings107(saved, hasStored = true, alreadyDone = false)
        assertEquals("baidu", migrated.defaultEngine)
        assertTrue(migrated.defaultEngineCustomized)
    }

    @Test
    fun completedMigrationKeepsEveryFieldUntouched() {
        val saved = Settings(
            searchEngines = listOf(SearchEngine.BAIDU),
            defaultEngine = "baidu",
            defaultEngineCustomized = true,
        )
        val migrated = migrateSettings107(saved, hasStored = true, alreadyDone = true)
        assertEquals(saved, migrated)
    }
}
