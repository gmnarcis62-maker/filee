package com.filee.pro.core.formats

import java.io.File
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction

/** خواندن امن متن: فایل‌های فارسی قدیمی (Windows-1256) و UTF-16 هم درست باز می‌شوند. */
object TextDecoding {

    private val DECLARED = Regex("""(?:encoding|charset)\s*=\s*["']?([A-Za-z0-9_\-]+)""", RegexOption.IGNORE_CASE)

    fun read(file: File): String = decode(file.readBytes())

    fun decode(bytes: ByteArray): String {
        fun at(i: Int) = if (i < bytes.size) bytes[i].toInt() and 0xFF else -1
        if (at(0) == 0xEF && at(1) == 0xBB && at(2) == 0xBF) return String(bytes, 3, bytes.size - 3, Charsets.UTF_8)
        if (at(0) == 0xFF && at(1) == 0xFE) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE)
        if (at(0) == 0xFE && at(1) == 0xFF) return String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE)
        strictUtf8(bytes)?.let { return it }

        // فقط وقتی UTF-8 معتبر نیست به کدگذاری اعلام‌شده در خود فایل یا Windows-1256 رجوع می‌شود.
        val head = String(bytes, 0, minOf(bytes.size, 1024), Charsets.ISO_8859_1)
        val declared = DECLARED.find(head)?.groupValues?.get(1)
            ?.takeUnless { it.startsWith("utf", ignoreCase = true) }
            ?.let { runCatching { Charset.forName(it) }.getOrNull() }
        return String(bytes, declared ?: Charset.forName("windows-1256"))
    }

    private fun strictUtf8(bytes: ByteArray): String? = try {
        Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
            .decode(ByteBuffer.wrap(bytes))
            .toString()
    } catch (_: CharacterCodingException) {
        null
    }

    private val ENTITY = Regex("""&(#[xX][0-9a-fA-F]{1,6}|#[0-9]{1,7}|[a-zA-Z]{2,8});""")
    private val NAMED = mapOf(
        "amp" to "&", "lt" to "<", "gt" to ">", "quot" to "\"", "apos" to "'", "nbsp" to " ",
        "zwnj" to "\u200C", "zwj" to "\u200D", "lrm" to "\u200E", "rlm" to "\u200F",
        "laquo" to "«", "raquo" to "»", "mdash" to "—", "ndash" to "–", "hellip" to "…"
    )

    /** بازگردانی موجودیت‌های HTML در یک گذر (بدون رمزگشایی دوباره). */
    fun unescapeHtml(input: String): String = ENTITY.replace(input) { m ->
        val key = m.groupValues[1]
        if (key.startsWith("#")) {
            val code = if (key[1] == 'x' || key[1] == 'X') key.substring(2).toIntOrNull(16) else key.substring(1).toIntOrNull()
            if (code != null && Character.isValidCodePoint(code)) String(Character.toChars(code)) else m.value
        } else {
            NAMED[key] ?: m.value
        }
    }

    /** نویسه‌های کنترلی که XML 1.0 مجاز نمی‌داند فایل DOCX/XLSX/EPUB را خراب می‌کنند. */
    fun stripInvalidXmlChars(input: String): String =
        input.filter { it == '\t' || it == '\n' || it == '\r' || (it >= ' ' && it != '\uFFFE' && it != '\uFFFF') }
}
