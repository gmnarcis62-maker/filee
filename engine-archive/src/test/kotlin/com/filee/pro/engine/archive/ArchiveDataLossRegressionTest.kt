package com.filee.pro.engine.archive

import com.filee.pro.core.engineapi.ConversionInputFile
import com.filee.pro.core.engineapi.ConversionOptions
import com.filee.pro.core.engineapi.ConversionRequest
import com.filee.pro.core.engineapi.ConversionResult
import com.filee.pro.core.formats.FormatRegistry
import kotlinx.coroutines.test.runTest
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ArchiveDataLossRegressionTest {
    @get:Rule
    val temp = TemporaryFolder()

    private fun tar(vararg entries: Pair<String, String>): File {
        val file = temp.newFile("in.tar")
        TarArchiveOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, text) ->
                val bytes = text.toByteArray()
                out.putArchiveEntry(TarArchiveEntry(name).apply { size = bytes.size.toLong() })
                out.write(bytes)
                out.closeArchiveEntry()
            }
        }
        return file
    }

    private suspend fun convert(input: File, target: String, options: ConversionOptions = ConversionOptions()) =
        ArchiveConversionEngine().convert(
            ConversionRequest(
                jobId = "j",
                inputs = listOf(ConversionInputFile(input, input.name, FormatRegistry.findById("TAR")!!, input.length())),
                targetFormat = FormatRegistry.findById(target)!!,
                outputDir = temp.newFolder("out"),
                outputBaseName = "o",
                options = options
            )
        ) {}

    @Test
    fun multiFileArchiveToGzFailsInsteadOfSilentlyDroppingFiles() = runTest {
        val result = convert(tar("a.txt" to "A", "b.txt" to "B"), "GZ")
        assertTrue(result is ConversionResult.Failure)
    }

    @Test
    fun duplicateEntryNamesAreBothExtracted() = runTest {
        val result = convert(
            tar("a.txt" to "first", "a.txt" to "second"),
            "ZIP",
            ConversionOptions(archiveOperation = com.filee.pro.core.engineapi.ArchiveOperation.EXTRACT_ARCHIVE)
        ) as ConversionResult.Success
        assertEquals(setOf("first", "second"), result.artifacts.map { it.file.readText() }.toSet())
    }
}
