package com.filee.pro.engine.cad3d

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.util.Base64

class FontOutlineConverterTest {
    // فونت کوچک واقعی (دو گلیف با منحنی درجه دو) ساخته‌شده با fontTools
    private val ttf = Base64.getDecoder().decode(listOf(
        "AAEAAAAKAIAAAwAgT1MvMkFmQacAAAEoAAAAYGNtYXAADADCAAABkAAAADRnbHlm738SMQAAAcwAAAAgaGVhZC9d/6gAAACsAAAA",
        "NmhoZWEEsgGSAAAA5AAAACRobXR4AfQAAAAAAYgAAAAGbG9jYQAQAAAAAAHEAAAABm1heHAABAAJAAABCAAAACBuYW1lAJlcyAAA",
        "AewAAAA8cG9zdABWAAAAAAIoAAAAJgABAAAAAQAA1ac3yV8PPPUAAwPoAAAAAOdb3gYAAAAA51veBgAAAAABkAK8AAAAAwACAAAA",
        "AAAAAAEAAAMg/zgAAAH0AAAAZAGQAAEAAAAAAAAAAAAAAAAAAAABAAEAAAACAAcAAQAAAAAAAgAAAAAAAAAAAAAAAAAAAAAAAwH0",
        "AZAABQAEAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAABAAAAAAAAAAAAAAAAPz8/PwAAAG8AbwAAAAAAAAAAAAAA",
        "AAAAAAAAAAAAAAAAAAAgAAAB9AAAAAAAAAAAAAIAAAADAAAAFAADAAEAAAAUAAQAIAAAAAQABAABAAAAb///AAAAb////5IAAQAA",
        "AAAAAAAAABAAAAABAAAAAAGQArwABgAAMyIRNDMhEWRkZAEsAfTI/UQAAAAABAA2AAEAAAAAAAEAAQAAAAEAAAAAAAIAAQABAAMA",
        "AQQJAAEAAgACAAMAAQQJAAIAAgAEVFIAVABSAAIAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAgAAAFIAAA=="
    ).joinToString(""))

    private fun flavor(font: ByteArray) = ByteBuffer.wrap(font).int

    @Test
    fun trueTypeConvertsToCffAndBackWithRealOutlines() {
        val otf = FontOutlineConverter.toCff(ttf)
        assertEquals(0x4F54544F, flavor(otf))
        val back = FontOutlineConverter.toTrueType(otf)
        assertEquals(0x00010000, flavor(back))
        val meta = FontConverter.inspectFont(back)
        assertEquals(2, meta.numGlyphs)
        assertEquals(true, "glyf" in meta.tables && "CFF " !in meta.tables)
    }

    @Test
    fun sameFlavorIsReturnedUnchanged() {
        assertArrayEquals(ttf, FontOutlineConverter.toTrueType(ttf))
    }
}
