package com.qingfeng.browser

import com.qingfeng.browser.core.BuiltinFonts
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class BuiltinFontsTest {
    @Test
    fun builtInSelectionIsStableAndRecognized() {
        val font = BuiltinFonts.ruanTang
        val selection = BuiltinFonts.selection(font)
        assertEquals("qfbuiltin:ruantang", selection)
        assertEquals(font, BuiltinFonts.find(selection))
        assertNotNull(BuiltinFonts.family(selection))
    }

    @Test
    fun importedFilePathIsNotMistakenForBuiltIn() {
        assertNull(BuiltinFonts.find(""))
        assertNull(BuiltinFonts.find("/data/user/0/com.qingfeng.browser/files/fonts/MyFont.ttf"))
        assertNull(BuiltinFonts.find("qfbuiltin:not-installed"))
    }

    @Test
    fun namesSwitchWithInterfaceLanguage() {
        assertEquals("软糖体", BuiltinFonts.displayName(BuiltinFonts.ruanTang, "zh"))
        assertEquals("RuanTang", BuiltinFonts.displayName(BuiltinFonts.ruanTang, "en"))
    }
}
