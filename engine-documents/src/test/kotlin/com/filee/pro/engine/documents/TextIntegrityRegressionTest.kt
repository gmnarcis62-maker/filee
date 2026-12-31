package com.filee.pro.engine.documents

import com.filee.pro.core.engineapi.ConversionInputFile
import com.filee.pro.core.engineapi.ConversionRequest
import com.filee.pro.core.engineapi.ConversionResult
import com.filee.pro.core.formats.FormatRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.util.zip.ZipFile

class TextIntegrityRegressionTest {
    @get:Rule
    val temp = TemporaryFolder()

    private suspend fun convert(name: String, bytes: ByteArray, from: String, to: String): File {
        val input = temp.newFile(name).apply { writeBytes(bytes) }
        val result = DocumentConversionEngine().convert(
            ConversionRequest(
                jobId = "j",
                inputs = listOf(ConversionInputFile(input, name, FormatRegistry.findById(from)!!, input.length())),
                targetFormat = FormatRegistry.findById(to)!!,
                outputDir = temp.newFolder(),
                outputBaseName = "o"
            )
        ) {}
        return (result as ConversionResult.Success).artifacts.single().file
    }

    @Test
    fun htmlKeepsTextOutsideParagraphsTablesAndNestedBlocks() = runTest {
        val html = "<body>مقدمه<div>الف<p>ب</p>پ</div><table><tr><td>سلول</td></tr></table><h4>ریز</h4>می&zwnj;شود</body>"
        val text = convert("a.html", html.toByteArray(), "HTML", "TXT").readText()
        listOf("مقدمه", "الف", "ب", "پ", "سلول", "ریز", "می\u200Cشود").forEach { assertTrue(it, text.contains(it)) }
    }

    @Test
    fun windows1256PlainTextIsReadCorrectly() = runTest {
        val text = convert("a.txt", "سلام".toByteArray(charset("windows-1256")), "TXT", "MD").readText()
        assertEquals("سلام", text)
    }

    @Test
    fun rtfFontTableNamesDoNotLeakIntoText() = runTest {
        val rtf = "{\\rtf1\\ansi{\\fonttbl{\\f0 Arial;}{\\f1 Tahoma;}}Body}"
        val text = convert("a.rtf", rtf.toByteArray(), "RTF", "TXT").readText()
        assertEquals("Body", text.trim())
    }

    @Test
    fun docxStripsInvalidXmlCharactersAndShipsHeadingStyles() = runTest {
        val docx = convert("a.md", "# عنوان\nx\u000Cy".toByteArray(), "MD", "DOCX")
        ZipFile(docx).use { zip ->
            val xml = zip.getInputStream(zip.getEntry("word/document.xml")).bufferedReader().readText()
            assertFalse(xml.contains('\u000C'))
            assertTrue(xml.contains("<w:rtl/>"))
            assertTrue(zip.getEntry("word/styles.xml") != null)
        }
    }
}
