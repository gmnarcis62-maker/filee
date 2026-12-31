package com.filee.pro.engine.cad3d

import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.util.Locale
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * تبدیل واقعی خطوط گلیف بین TrueType (جدول glyf، منحنی درجه دو) و OpenType-CFF (منحنی درجه سه).
 * دستورهای hinting منتقل نمی‌شوند؛ فونت متغیر به نمونه پیش‌فرض تبدیل می‌شود.
 */
object FontOutlineConverter {

    private const val OTTO = 0x4F54544F
    private const val TRUETYPE = 0x00010000

    private class Pt(val x: Double, val y: Double, val on: Boolean = true)

    /** هر قطعه: ۲ عدد = خط تا (x,y)؛ ۶ عدد = منحنی درجه سه. */
    private class Contour(val start: Pt, val segments: MutableList<DoubleArray> = mutableListOf())

    private val variationTables = setOf("fvar", "gvar", "avar", "cvar", "HVAR", "MVAR", "VVAR", "STAT")

    fun toCff(font: ByteArray): ByteArray {
        if (ByteBuffer.wrap(font).int == OTTO) return font
        val (flavor, tables) = readSfnt(font)
        require("glyf" in tables && "loca" in tables) { "این فونت جدول خطوط TrueType (glyf) ندارد." }
        val head = tables.getValue("head")
        val numGlyphs = u16(tables.getValue("maxp"), 4)
        val unitsPerEm = u16(head, 18)
        val glyphs = readGlyf(tables.getValue("glyf"), tables.getValue("loca"), u16(head, 50) != 0, numGlyphs)
        val advances = readAdvances(tables.getValue("hhea"), tables.getValue("hmtx"), numGlyphs)

        val charStrings = (0 until numGlyphs).map { index ->
            encodeCharString(advances[index], glyphToCubic(glyphs(index)))
        }
        val result = LinkedHashMap(tables)
        (variationTables + listOf("glyf", "loca", "cvt ", "fpgm", "prep", "gasp", "hdmx", "LTSH", "VDMX", "DSIG"))
            .forEach { result.remove(it) }
        result["CFF "] = buildCff(charStrings, unitsPerEm, head)
        result["maxp"] = bytes { writeInt(0x00005000); writeShort(numGlyphs) }
        result["post"] = postWithoutNames(tables["post"])
        return writeSfnt(OTTO, result)
    }

    fun toTrueType(font: ByteArray): ByteArray {
        if (ByteBuffer.wrap(font).int != OTTO) return font
        val (flavor, tables) = readSfnt(font)
        require("CFF " in tables) { "فونت‌های CFF2 (متغیر) هنوز قابل تبدیل به TrueType نیستند." }
        val head = tables.getValue("head").copyOf()
        val unitsPerEm = u16(head, 18)
        val cff = CffReader(tables.getValue("CFF "), unitsPerEm)
        val numGlyphs = cff.glyphCount
        require(numGlyphs == u16(tables.getValue("maxp"), 4)) { "تعداد گلیف‌های فونت ناسازگار است." }
        val advances = readAdvances(tables.getValue("hhea"), tables.getValue("hmtx"), numGlyphs)
        val tolerance = unitsPerEm / 1000.0

        val glyf = ByteArrayOutputStream()
        val loca = ByteBuffer.allocate((numGlyphs + 1) * 4)
        val lsbs = IntArray(numGlyphs)
        var maxPoints = 0
        var maxContours = 0
        var fontBox: IntArray? = null
        for (index in 0 until numGlyphs) {
            loca.putInt(glyf.size())
            // جهت کانتورها در TrueType برعکس CFF است
            val contours = cff.outline(index).map { toQuadratic(it, tolerance).asReversed() }.filter { it.size > 1 }
            if (contours.isEmpty()) continue
            val xs = contours.map { c -> IntArray(c.size) { c[it].x.roundToInt() } }
            val ys = contours.map { c -> IntArray(c.size) { c[it].y.roundToInt() } }
            val box = intArrayOf(
                xs.minOf { it.min() }, ys.minOf { it.min() },
                xs.maxOf { it.max() }, ys.maxOf { it.max() }
            )
            val pointCount = contours.sumOf { it.size }
            require(pointCount < 65536 && box.all { it in -32768..32767 }) { "گلیف $index برای TrueType بیش از حد بزرگ است." }
            lsbs[index] = box[0]
            maxPoints = maxOf(maxPoints, pointCount)
            maxContours = maxOf(maxContours, contours.size)
            val union = fontBox
            fontBox = if (union == null) box else intArrayOf(
                minOf(union[0], box[0]), minOf(union[1], box[1]), maxOf(union[2], box[2]), maxOf(union[3], box[3])
            )
            glyf.write(bytes {
                writeShort(contours.size)
                box.forEach { writeShort(it) }
                var end = -1
                contours.forEach { end += it.size; writeShort(end) }
                writeShort(0) // instructionLength
                contours.forEach { c -> c.forEach { writeByte(if (it.on) 1 else 0) } }
                var previous = 0
                xs.forEach { a -> a.forEach { writeShort(it - previous); previous = it } }
                previous = 0
                ys.forEach { a -> a.forEach { writeShort(it - previous); previous = it } }
            })
            while (glyf.size() % 4 != 0) glyf.write(0)
        }
        loca.putInt(glyf.size())

        val box = fontBox ?: intArrayOf(0, 0, 0, 0)
        ByteBuffer.wrap(head).apply {
            for (i in 0..3) putShort(36 + i * 2, box[i].toShort())
            putShort(50, 1) // indexToLocFormat = long
        }
        val result = LinkedHashMap(tables)
        (variationTables + listOf("CFF ", "VORG", "DSIG")).forEach { result.remove(it) }
        result["head"] = head
        result["glyf"] = glyf.toByteArray()
        result["loca"] = loca.array()
        result["maxp"] = bytes {
            writeInt(TRUETYPE); writeShort(numGlyphs); writeShort(maxPoints); writeShort(maxContours)
            writeShort(0); writeShort(0); writeShort(2) // composite، مناطق
            repeat(8) { writeShort(0) }
        }
        result["hmtx"] = bytes { for (i in 0 until numGlyphs) { writeShort(advances[i]); writeShort(lsbs[i]) } }
        result["hhea"] = tables.getValue("hhea").copyOf().also { ByteBuffer.wrap(it).putShort(34, numGlyphs.toShort()) }
        result["post"] = postWithoutNames(tables["post"])
        return writeSfnt(TRUETYPE, result)
    }

    // ---------- SFNT ----------

    private fun readSfnt(font: ByteArray): Pair<Int, LinkedHashMap<String, ByteArray>> {
        val bb = ByteBuffer.wrap(font)
        val flavor = bb.int
        val count = bb.short.toInt() and 0xFFFF
        val tables = LinkedHashMap<String, ByteArray>()
        for (i in 0 until count) {
            val at = 12 + i * 16
            val tag = String(font, at, 4, Charsets.ISO_8859_1)
            val offset = bb.getInt(at + 8)
            val length = bb.getInt(at + 12)
            require(offset >= 0 && length >= 0 && offset + length <= font.size) { "فایل فونت ناقص است." }
            tables[tag] = font.copyOfRange(offset, offset + length)
        }
        listOf("head", "hhea", "hmtx", "maxp").forEach { require(it in tables) { "جدول $it در فونت وجود ندارد." } }
        return flavor to tables
    }

    private fun checksum(data: ByteArray): Int {
        var sum = 0
        for (i in data.indices) sum += (data[i].toInt() and 0xFF) shl (24 - 8 * (i % 4))
        return sum
    }

    private fun writeSfnt(flavor: Int, tables: Map<String, ByteArray>): ByteArray {
        val tags = tables.keys.sorted()
        var power = 1
        var log = 0
        while (power * 2 <= tags.size) { power *= 2; log++ }
        val data = tags.associateWith { tag ->
            if (tag == "head") tables.getValue(tag).copyOf().also { ByteBuffer.wrap(it).putInt(8, 0) } else tables.getValue(tag)
        }
        val total = 12 + tags.size * 16 + data.values.sumOf { (it.size + 3) and -4 }
        val out = ByteBuffer.allocate(total)
        out.putInt(flavor)
        out.putShort(tags.size.toShort())
        out.putShort((power * 16).toShort())
        out.putShort(log.toShort())
        out.putShort((tags.size * 16 - power * 16).toShort())
        var offset = 12 + tags.size * 16
        var headOffset = 0
        tags.forEach { tag ->
            val table = data.getValue(tag)
            out.put(tag.toByteArray(Charsets.ISO_8859_1))
            out.putInt(checksum(table))
            out.putInt(offset)
            out.putInt(table.size)
            if (tag == "head") headOffset = offset
            offset += (table.size + 3) and -4
        }
        tags.forEach { tag ->
            val table = data.getValue(tag)
            out.put(table)
            repeat(((table.size + 3) and -4) - table.size) { out.put(0) }
        }
        val result = out.array()
        ByteBuffer.wrap(result).putInt(headOffset + 8, 0xB1B0AFBA.toInt() - checksum(result))
        return result
    }

    private fun postWithoutNames(post: ByteArray?): ByteArray {
        val out = ByteArray(32)
        post?.copyInto(out, 0, 0, minOf(32, post.size))
        ByteBuffer.wrap(out).putInt(0, 0x00030000)
        return out
    }

    private fun readAdvances(hhea: ByteArray, hmtx: ByteArray, numGlyphs: Int): IntArray {
        val metrics = u16(hhea, 34).coerceAtLeast(1)
        return IntArray(numGlyphs) { u16(hmtx, minOf(it, metrics - 1) * 4) }
    }

    // ---------- glyf ----------

    private fun readGlyf(
        glyf: ByteArray,
        loca: ByteArray,
        longLoca: Boolean,
        numGlyphs: Int
    ): (Int) -> List<List<Pt>> {
        fun offset(i: Int) = if (longLoca) ByteBuffer.wrap(loca).getInt(i * 4) else u16(loca, i * 2) * 2

        fun read(index: Int, depth: Int): List<List<Pt>> {
            require(index in 0 until numGlyphs && depth < 8) { "ساختار گلیف مرکب معتبر نیست." }
            val start = offset(index)
            if (offset(index + 1) <= start) return emptyList()
            val bb = ByteBuffer.wrap(glyf)
            bb.position(start)
            val contourCount = bb.short.toInt()
            bb.position(start + 10)
            if (contourCount >= 0) {
                val ends = IntArray(contourCount) { bb.short.toInt() and 0xFFFF }
                val pointCount = if (contourCount == 0) 0 else ends.last() + 1
                val instructions = bb.short.toInt() and 0xFFFF
                bb.position(bb.position() + instructions)
                val flags = IntArray(pointCount)
                var i = 0
                while (i < pointCount) {
                    val flag = bb.get().toInt() and 0xFF
                    flags[i++] = flag
                    if (flag and 8 != 0) {
                        var repeats = bb.get().toInt() and 0xFF
                        while (repeats-- > 0 && i < pointCount) flags[i++] = flag
                    }
                }
                fun coordinates(shortBit: Int, sameBit: Int): IntArray {
                    var value = 0
                    return IntArray(pointCount) { p ->
                        val f = flags[p]
                        if (f and shortBit != 0) {
                            val delta = bb.get().toInt() and 0xFF
                            value += if (f and sameBit != 0) delta else -delta
                        } else if (f and sameBit == 0) {
                            value += bb.short.toInt()
                        }
                        value
                    }
                }
                val xs = coordinates(2, 16)
                val ys = coordinates(4, 32)
                var first = 0
                return ends.map { end ->
                    val contour = (first..end).map { Pt(xs[it].toDouble(), ys[it].toDouble(), flags[it] and 1 != 0) }
                    first = end + 1
                    contour
                }
            }
            val result = mutableListOf<List<Pt>>()
            do {
                val flags = bb.short.toInt() and 0xFFFF
                val component = bb.short.toInt() and 0xFFFF
                val words = flags and 1 != 0
                val isOffset = flags and 2 != 0
                fun arg(): Int = when {
                    words && isOffset -> bb.short.toInt()
                    words -> bb.short.toInt() and 0xFFFF
                    isOffset -> bb.get().toInt()
                    else -> bb.get().toInt() and 0xFF
                }
                val arg1 = arg()
                val arg2 = arg()
                fun fixed() = bb.short.toInt() / 16384.0
                var a = 1.0
                var b = 0.0
                var c = 0.0
                var d = 1.0
                if (flags and 8 != 0) {
                    a = fixed(); d = a
                } else if (flags and 64 != 0) {
                    a = fixed(); d = fixed()
                } else if (flags and 128 != 0) {
                    a = fixed(); b = fixed(); c = fixed(); d = fixed()
                }
                val child = read(component, depth + 1).map { contour ->
                    contour.map { Pt(a * it.x + c * it.y, b * it.x + d * it.y, it.on) }
                }
                var dx = arg1.toDouble()
                var dy = arg2.toDouble()
                if (!isOffset) {
                    val parent = result.flatten()
                    val points = child.flatten()
                    require(arg1 in parent.indices && arg2 in points.indices) { "گلیف مرکب نامعتبر است." }
                    dx = parent[arg1].x - points[arg2].x
                    dy = parent[arg1].y - points[arg2].y
                }
                child.forEach { contour -> result.add(contour.map { Pt(it.x + dx, it.y + dy, it.on) }) }
            } while (flags and 32 != 0)
            return result
        }
        return { read(it, 0) }
    }

    private fun mid(a: Pt, b: Pt) = Pt((a.x + b.x) / 2, (a.y + b.y) / 2)

    private fun glyphToCubic(contours: List<List<Pt>>): List<Contour> = contours.filter { it.size > 1 }.map { source ->
        // برای CFF جهت کانتور برعکس می‌شود
        val points = source.asReversed()
        val firstOn = points.indexOfFirst { it.on }
        val start: Pt
        val rest: List<Pt>
        if (firstOn >= 0) {
            start = points[firstOn]
            rest = points.drop(firstOn + 1) + points.take(firstOn) + start
        } else {
            start = mid(points.last(), points.first())
            rest = points + start
        }
        val contour = Contour(start)
        var current = start
        var control: Pt? = null
        fun quad(q: Pt, end: Pt) {
            val from = current
            contour.segments.add(
                doubleArrayOf(
                    from.x + 2.0 / 3 * (q.x - from.x), from.y + 2.0 / 3 * (q.y - from.y),
                    end.x + 2.0 / 3 * (q.x - end.x), end.y + 2.0 / 3 * (q.y - end.y),
                    end.x, end.y
                )
            )
            current = end
        }
        for (p in rest) {
            val pending = control
            if (p.on) {
                if (pending != null) quad(pending, p) else {
                    contour.segments.add(doubleArrayOf(p.x, p.y))
                    current = p
                }
                control = null
            } else {
                if (pending != null) quad(pending, mid(pending, p))
                control = p
            }
        }
        contour
    }

    // ---------- cubic -> quadratic ----------

    private fun toQuadratic(contour: Contour, tolerance: Double): List<Pt> {
        val points = mutableListOf(contour.start)
        var current = contour.start
        fun cubic(p0: Pt, c1x: Double, c1y: Double, c2x: Double, c2y: Double, x: Double, y: Double, depth: Int) {
            val ex = x - 3 * c2x + 3 * c1x - p0.x
            val ey = y - 3 * c2y + 3 * c1y - p0.y
            if (depth >= 8 || sqrt(ex * ex + ey * ey) * sqrt(3.0) / 36 <= tolerance) {
                points.add(Pt((3 * (c1x + c2x) - p0.x - x) / 4, (3 * (c1y + c2y) - p0.y - y) / 4, false))
                points.add(Pt(x, y))
                return
            }
            val abx = (p0.x + c1x) / 2
            val aby = (p0.y + c1y) / 2
            val bcx = (c1x + c2x) / 2
            val bcy = (c1y + c2y) / 2
            val cdx = (c2x + x) / 2
            val cdy = (c2y + y) / 2
            val abcx = (abx + bcx) / 2
            val abcy = (aby + bcy) / 2
            val bcdx = (bcx + cdx) / 2
            val bcdy = (bcy + cdy) / 2
            val half = Pt((abcx + bcdx) / 2, (abcy + bcdy) / 2)
            cubic(p0, abx, aby, abcx, abcy, half.x, half.y, depth + 1)
            cubic(half, bcdx, bcdy, cdx, cdy, x, y, depth + 1)
        }
        for (s in contour.segments) {
            if (s.size == 2) points.add(Pt(s[0], s[1]))
            else cubic(current, s[0], s[1], s[2], s[3], s[4], s[5], 0)
            current = points.last()
        }
        val first = points.first()
        val last = points.last()
        if (points.size > 1 && abs(first.x - last.x) < 0.5 && abs(first.y - last.y) < 0.5) points.removeAt(points.size - 1)
        return points
    }

    // ---------- CFF writer ----------

    private fun DataOutputStream.number(value: Double) {
        val fixed = (value * 65536).roundToInt()
        if (fixed and 0xFFFF == 0) {
            val v = fixed shr 16
            when {
                v in -107..107 -> writeByte(v + 139)
                v in 108..1131 -> { writeByte((v - 108) / 256 + 247); writeByte((v - 108) % 256) }
                v in -1131..-108 -> { writeByte((-v - 108) / 256 + 251); writeByte((-v - 108) % 256) }
                else -> { writeByte(28); writeShort(v) }
            }
        } else {
            writeByte(255)
            writeInt(fixed)
        }
    }

    private fun encodeCharString(advance: Int, contours: List<Contour>): ByteArray = bytes {
        // مختصات روی شبکه 16.16 گرد می‌شوند تا خطای تجمعی نسبی ایجاد نشود
        fun snap(v: Double) = floor(v * 65536 + 0.5) / 65536
        var x = 0.0
        var y = 0.0
        fun moveBy(tx: Double, ty: Double) {
            val nx = snap(tx)
            val ny = snap(ty)
            number(nx - x)
            number(ny - y)
            x = nx
            y = ny
        }
        number(advance.toDouble().coerceAtMost(32767.0))
        contours.forEach { c ->
            moveBy(c.start.x, c.start.y)
            writeByte(21) // rmoveto
            c.segments.forEach { s ->
                for (i in s.indices step 2) moveBy(s[i], s[i + 1])
                writeByte(if (s.size == 2) 5 else 8) // rlineto / rrcurveto
            }
        }
        writeByte(14) // endchar
    }

    private fun index(items: List<ByteArray>): ByteArray = bytes {
        writeShort(items.size)
        if (items.isNotEmpty()) {
            writeByte(4)
            var offset = 1
            writeInt(offset)
            items.forEach { offset += it.size; writeInt(offset) }
            items.forEach { write(it) }
        }
    }

    private fun DataOutputStream.dictInt(v: Int) {
        writeByte(29)
        writeInt(v)
    }

    private fun DataOutputStream.dictReal(v: Double) {
        writeByte(30)
        val text = String.format(Locale.US, "%.10f", v).trimEnd('0').trimEnd('.')
        val nibbles = text.map { if (it == '.') 10 else if (it == '-') 14 else it - '0' }.toMutableList()
        nibbles.add(15)
        if (nibbles.size % 2 != 0) nibbles.add(15)
        for (i in nibbles.indices step 2) writeByte(nibbles[i] * 16 + nibbles[i + 1])
    }

    private fun buildCff(charStrings: List<ByteArray>, unitsPerEm: Int, head: ByteArray): ByteArray {
        val glyphCount = charStrings.size
        val header = byteArrayOf(1, 0, 4, 4)
        val names = index(listOf("FileeConverted".toByteArray()))
        val strings = index((1 until glyphCount).map { "g$it".toByteArray() })
        val globalSubrs = index(emptyList())
        val charset = bytes {
            writeByte(2)
            if (glyphCount > 1) {
                writeShort(391)
                writeShort(glyphCount - 2)
            }
        }
        val charIndex = index(charStrings)
        val privateDict = bytes { dictInt(0); writeByte(20); dictInt(0); writeByte(21) }
        val bbox = ByteBuffer.wrap(head, 36, 8)
        val box = IntArray(4) { bbox.short.toInt() }

        fun topDict(charsetAt: Int, charStringsAt: Int, privateAt: Int) = bytes {
            box.forEach { dictInt(it) }
            writeByte(5)
            if (unitsPerEm != 1000) {
                val scale = 1.0 / unitsPerEm
                listOf(scale, 0.0, 0.0, scale, 0.0, 0.0).forEach { dictReal(it) }
                writeByte(12); writeByte(7)
            }
            dictInt(charsetAt); writeByte(15)
            dictInt(charStringsAt); writeByte(17)
            dictInt(privateDict.size); dictInt(privateAt); writeByte(18)
        }

        val topSize = index(listOf(topDict(0, 0, 0))).size
        val charsetAt = header.size + names.size + topSize + strings.size + globalSubrs.size
        val charStringsAt = charsetAt + charset.size
        val privateAt = charStringsAt + charIndex.size
        val top = index(listOf(topDict(charsetAt, charStringsAt, privateAt)))
        return header + names + top + strings + globalSubrs + charset + charIndex + privateDict
    }

    // ---------- CFF reader + Type 2 interpreter ----------

    private class CffReader(private val data: ByteArray, unitsPerEm: Int) {
        private val globalSubrs: List<IntRange>
        private val charStrings: List<IntRange>
        private val localSubrs: List<List<IntRange>>
        private val scales: DoubleArray
        private var fdSelect: IntArray
        val glyphCount: Int

        init {
            var position = data[2].toInt() and 0xFF
            position = readIndex(position).second
            val (tops, afterTop) = readIndex(position)
            val (_, afterStrings) = readIndex(afterTop)
            globalSubrs = readIndex(afterStrings).first
            val top = readDict(tops.first())
            charStrings = readIndex(top[17]!![0].toInt()).first
            glyphCount = charStrings.size
            val topScale = top[1207]?.get(0)
            fdSelect = IntArray(glyphCount)
            val fdArray = top[1236]?.get(0)?.toInt()
            val fontDicts = if (fdArray != null) readIndex(fdArray).first.map { readDict(it) } else listOf(top)
            if (fdArray != null) readFdSelect(top[1237]!![0].toInt())
            localSubrs = fontDicts.map { dict ->
                val privateEntry = dict[18] ?: return@map emptyList<IntRange>()
                val size = privateEntry[0].toInt()
                val offset = privateEntry[1].toInt()
                val subrs = readDict(offset until offset + size)[19]?.get(0)?.toInt()
                if (subrs == null) emptyList() else readIndex(offset + subrs).first
            }
            scales = DoubleArray(fontDicts.size) { i ->
                val own = if (fdArray != null) fontDicts[i][1207]?.get(0) else null
                val matrix = when {
                    own != null && topScale != null -> own * topScale
                    else -> own ?: topScale ?: 0.001
                }
                matrix * unitsPerEm
            }
        }

        private fun u8(at: Int) = data[at].toInt() and 0xFF

        private fun readIndex(at: Int): Pair<List<IntRange>, Int> {
            val count = (u8(at) shl 8) or u8(at + 1)
            if (count == 0) return emptyList<IntRange>() to at + 2
            val size = u8(at + 2)
            fun offset(i: Int): Int {
                var v = 0
                for (k in 0 until size) v = (v shl 8) or u8(at + 3 + i * size + k)
                return v
            }
            val base = at + 2 + (count + 1) * size
            val items = (0 until count).map { base + offset(it) until base + offset(it + 1) }
            return items to base + offset(count)
        }

        private fun readDict(range: IntRange): Map<Int, List<Double>> {
            val result = HashMap<Int, List<Double>>()
            val operands = mutableListOf<Double>()
            var i = range.first
            while (i <= range.last) {
                val b = u8(i++)
                when {
                    b <= 21 -> {
                        val op = if (b == 12) 1200 + u8(i++) else b
                        result[op] = operands.toList()
                        operands.clear()
                    }
                    b == 28 -> { operands.add(((u8(i) shl 8) or u8(i + 1)).toShort().toDouble()); i += 2 }
                    b == 29 -> { operands.add(ByteBuffer.wrap(data, i, 4).int.toDouble()); i += 4 }
                    b == 30 -> {
                        val text = StringBuilder()
                        var done = false
                        while (!done) {
                            val byte = u8(i++)
                            for (n in intArrayOf(byte shr 4, byte and 15)) {
                                if (done) break
                                when (n) {
                                    in 0..9 -> text.append(n)
                                    10 -> text.append('.')
                                    11 -> text.append('E')
                                    12 -> text.append("E-")
                                    14 -> text.append('-')
                                    15 -> done = true
                                }
                            }
                        }
                        operands.add(text.toString().toDoubleOrNull() ?: 0.0)
                    }
                    b in 32..246 -> operands.add((b - 139).toDouble())
                    b in 247..250 -> operands.add(((b - 247) * 256 + u8(i++) + 108).toDouble())
                    b in 251..254 -> operands.add((-(b - 251) * 256 - u8(i++) - 108).toDouble())
                }
            }
            return result
        }

        private fun readFdSelect(at: Int) {
            when (u8(at)) {
                0 -> for (g in 0 until glyphCount) fdSelect[g] = u8(at + 1 + g)
                3 -> {
                    val ranges = (u8(at + 1) shl 8) or u8(at + 2)
                    for (r in 0 until ranges) {
                        val p = at + 3 + r * 3
                        val first = (u8(p) shl 8) or u8(p + 1)
                        val next = (u8(p + 3) shl 8) or u8(p + 4)
                        for (g in first until minOf(next, glyphCount)) fdSelect[g] = u8(p + 2)
                    }
                }
                else -> error("قالب FDSelect پشتیبانی نمی‌شود.")
            }
        }

        fun outline(glyph: Int): List<Contour> {
            val fd = fdSelect[glyph]
            val local = localSubrs[fd]
            val scale = scales[fd]
            val contours = mutableListOf<Contour>()
            val stack = ArrayList<Double>()
            var x = 0.0
            var y = 0.0
            var stems = 0
            var finished = false

            fun move(dx: Double, dy: Double) {
                x += dx
                y += dy
                contours.add(Contour(Pt(x * scale, y * scale)))
            }
            fun line(dx: Double, dy: Double) {
                x += dx
                y += dy
                contours.last().segments.add(doubleArrayOf(x * scale, y * scale))
            }
            fun curve(dxa: Double, dya: Double, dxb: Double, dyb: Double, dxc: Double, dyc: Double) {
                val x1 = x + dxa
                val y1 = y + dya
                val x2 = x1 + dxb
                val y2 = y1 + dyb
                x = x2 + dxc
                y = y2 + dyc
                contours.last().segments.add(
                    doubleArrayOf(x1 * scale, y1 * scale, x2 * scale, y2 * scale, x * scale, y * scale)
                )
            }

            fun run(range: IntRange, depth: Int) {
                require(depth <= 10) { "زیرروال‌های فونت بیش از حد تو در تو هستند." }
                var i = range.first
                while (i <= range.last && !finished) {
                    val b = u8(i++)
                    if (b == 28) { stack.add(((u8(i) shl 8) or u8(i + 1)).toShort().toDouble()); i += 2; continue }
                    if (b == 255) { stack.add(ByteBuffer.wrap(data, i, 4).int / 65536.0); i += 4; continue }
                    if (b >= 32) {
                        stack.add(
                            when {
                                b <= 246 -> (b - 139).toDouble()
                                b <= 250 -> ((b - 247) * 256 + u8(i++) + 108).toDouble()
                                else -> (-(b - 251) * 256 - u8(i++) - 108).toDouble()
                            }
                        )
                        continue
                    }
                    val s = stack
                    when (b) {
                        1, 3, 18, 23 -> stems += s.size / 2
                        19, 20 -> { stems += s.size / 2; i += (stems + 7) / 8 }
                        21 -> move(s[s.size - 2], s[s.size - 1])
                        22 -> move(s.last(), 0.0)
                        4 -> move(0.0, s.last())
                        5 -> for (k in 0 until s.size - 1 step 2) line(s[k], s[k + 1])
                        6, 7 -> {
                            var horizontal = b == 6
                            for (v in s) {
                                if (horizontal) line(v, 0.0) else line(0.0, v)
                                horizontal = !horizontal
                            }
                        }
                        8 -> for (k in 0 until s.size - 5 step 6) curve(s[k], s[k + 1], s[k + 2], s[k + 3], s[k + 4], s[k + 5])
                        24 -> {
                            var k = 0
                            while (k + 8 <= s.size) { curve(s[k], s[k + 1], s[k + 2], s[k + 3], s[k + 4], s[k + 5]); k += 6 }
                            line(s[k], s[k + 1])
                        }
                        25 -> {
                            var k = 0
                            while (k + 8 <= s.size) { line(s[k], s[k + 1]); k += 2 }
                            curve(s[k], s[k + 1], s[k + 2], s[k + 3], s[k + 4], s[k + 5])
                        }
                        26, 27 -> { // vvcurveto / hhcurveto
                            var k = s.size % 2
                            var extra = if (k == 1) s[0] else 0.0
                            while (k + 4 <= s.size) {
                                if (b == 26) curve(extra, s[k], s[k + 1], s[k + 2], 0.0, s[k + 3])
                                else curve(s[k], extra, s[k + 1], s[k + 2], s[k + 3], 0.0)
                                extra = 0.0
                                k += 4
                            }
                        }
                        30, 31 -> { // vhcurveto / hvcurveto
                            var horizontal = b == 31
                            var k = 0
                            while (k + 4 <= s.size) {
                                val last = if (s.size - k == 5) s[k + 4] else 0.0
                                if (horizontal) curve(s[k], 0.0, s[k + 1], s[k + 2], last, s[k + 3])
                                else curve(0.0, s[k], s[k + 1], s[k + 2], s[k + 3], last)
                                horizontal = !horizontal
                                k += 4
                            }
                        }
                        10, 29 -> {
                            val subrs = if (b == 10) local else globalSubrs
                            val bias = if (subrs.size < 1240) 107 else if (subrs.size < 33900) 1131 else 32768
                            val number = s.removeAt(s.size - 1).toInt() + bias
                            run(subrs[number], depth + 1)
                            continue
                        }
                        11 -> return
                        14 -> {
                            require(s.size < 4) { "گلیف ترکیبی قدیمی (seac) پشتیبانی نمی‌شود." }
                            finished = true
                        }
                        12 -> when (val op = u8(i++)) {
                            35 -> {
                                curve(s[0], s[1], s[2], s[3], s[4], s[5])
                                curve(s[6], s[7], s[8], s[9], s[10], s[11])
                            }
                            34 -> {
                                curve(s[0], 0.0, s[1], s[2], s[3], 0.0)
                                curve(s[4], 0.0, s[5], -s[2], s[6], 0.0)
                            }
                            36 -> {
                                curve(s[0], s[1], s[2], s[3], s[4], 0.0)
                                curve(s[5], 0.0, s[6], s[7], s[8], -(s[1] + s[3] + s[7]))
                            }
                            37 -> {
                                val dx = s[0] + s[2] + s[4] + s[6] + s[8]
                                val dy = s[1] + s[3] + s[5] + s[7] + s[9]
                                curve(s[0], s[1], s[2], s[3], s[4], s[5])
                                val horizontal = abs(dx) > abs(dy)
                                curve(s[6], s[7], s[8], s[9], if (horizontal) s[10] else -dx, if (horizontal) -dy else s[10])
                            }
                            else -> error("دستور Type2 پشتیبانی نمی‌شود: 12 $op")
                        }
                        else -> error("دستور Type2 ناشناخته: $b")
                    }
                    stack.clear()
                }
            }
            run(charStrings[glyph], 0)
            return contours
        }
    }

    // ---------- helpers ----------

    private fun u16(data: ByteArray, at: Int): Int =
        ((data[at].toInt() and 0xFF) shl 8) or (data[at + 1].toInt() and 0xFF)

    private inline fun bytes(block: DataOutputStream.() -> Unit): ByteArray {
        val out = ByteArrayOutputStream()
        DataOutputStream(out).apply(block).flush()
        return out.toByteArray()
    }
}
