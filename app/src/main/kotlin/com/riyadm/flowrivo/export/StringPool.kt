package com.riyadm.flowrivo.export

/**
 * The string table used by compiled XML and by resources.arsc.
 * Strings nobody changes keep their original bytes, so an untouched pool writes back identically.
 */
class StringPool private constructor(private val items: MutableList<ByteArray>, val utf8: Boolean, private val styleOffsets: IntArray, private val styles: ByteArray) {
    constructor(strings: List<String>, utf8: Boolean) : this(strings.mapTo(ArrayList()) { encode(it, utf8) }, utf8, IntArray(0), ByteArray(0))

    val size get() = items.size
    /** Strings with bold or links inside come first and are tied to a style, so they must not change length. */
    val styled get() = styleOffsets.size
    operator fun get(i: Int): String = decode(items[i], utf8)
    operator fun set(i: Int, s: String) { require(i >= styled) { "String $i carries styling" }; items[i] = encode(s, utf8) }

    fun write(): ByteArray {
        val data = Out(); val offsets = IntArray(items.size) { i -> data.size().also { data.raw(items[i]) } }; data.pad4()
        val start = HEADER + 4 * (items.size + styleOffsets.size); val total = start + data.size() + styles.size
        return Out().apply {
            u16(TYPE); u16(HEADER); i32(total); i32(items.size); i32(styleOffsets.size); i32(if (utf8) UTF8 else 0); i32(start); i32(if (styleOffsets.isEmpty()) 0 else start + data.size())
            offsets.forEach(::i32); styleOffsets.forEach(::i32); raw(data.toByteArray()); raw(styles)
        }.toByteArray()
    }

    companion object {
        const val TYPE = 0x0001; private const val HEADER = 28; private const val UTF8 = 0x100

        fun read(b: ByteArray, at: Int): StringPool {
            if (b.u16(at) != TYPE) throw PackException("There is no string table where one belongs")
            val head = b.u16(at + 2); val size = b.i32(at + 4); val n = b.i32(at + 8); val ns = b.i32(at + 12); val utf8 = b.i32(at + 16) and UTF8 != 0; val start = at + b.i32(at + 20); val styles = b.i32(at + 24)
            val items = (0 until n).mapTo(ArrayList(n)) { i -> val o = start + b.i32(at + head + 4 * i); b.copyOfRange(o, end(b, o, utf8)) }
            return StringPool(items, utf8, IntArray(ns) { b.i32(at + head + 4 * (n + it)) }, if (ns == 0) ByteArray(0) else b.copyOfRange(at + styles, at + size))
        }

        /** Where the string that begins at [o] stops, its closing zero included. */
        private fun end(b: ByteArray, o: Int, utf8: Boolean): Int = if (utf8) {
            var p = o + if (b.u8(o) and 0x80 != 0) 2 else 1
            val n = if (b.u8(p) and 0x80 != 0) ((b.u8(p) and 0x7F) shl 8 or b.u8(p + 1)).also { p += 2 } else b.u8(p).also { p += 1 }
            p + n + 1
        } else {
            val long = b.u16(o) and 0x8000 != 0; val n = if (long) (b.u16(o) and 0x7FFF) shl 16 or b.u16(o + 2) else b.u16(o)
            o + (if (long) 4 else 2) + n * 2 + 2
        }

        private fun decode(r: ByteArray, utf8: Boolean): String {
            if (!utf8) { val p = if (r.u16(0) and 0x8000 != 0) 4 else 2; return String(r, p, r.size - p - 2, Charsets.UTF_16LE) }
            var p = if (r.u8(0) and 0x80 != 0) 2 else 1; p += if (r.u8(p) and 0x80 != 0) 2 else 1
            val s = StringBuilder(r.size); val e = r.size - 1
            // Android stores emoji as two halves of three bytes each. Four-byte forms are read as well.
            while (p < e) { val c = r.u8(p); when {
                c < 0x80 -> { s.append(c.toChar()); p++ }
                c < 0xE0 -> { s.append(((c and 0x1F) shl 6 or (r.u8(p + 1) and 0x3F)).toChar()); p += 2 }
                c < 0xF0 -> { s.append(((c and 0x0F) shl 12 or ((r.u8(p + 1) and 0x3F) shl 6) or (r.u8(p + 2) and 0x3F)).toChar()); p += 3 }
                else -> { s.appendCodePoint((c and 0x07) shl 18 or ((r.u8(p + 1) and 0x3F) shl 12) or ((r.u8(p + 2) and 0x3F) shl 6) or (r.u8(p + 3) and 0x3F)); p += 4 }
            } }
            return s.toString()
        }

        private fun encode(s: String, utf8: Boolean): ByteArray = Out().apply {
            if (!utf8) { if (s.length > 0x7FFF) { u16(0x8000 or (s.length shr 16)); u16(s.length) } else u16(s.length); s.forEach { u16(it.code) }; u16(0); return@apply }
            val body = Out(); s.forEach { c -> val v = c.code; when { v in 1..0x7F -> body.write(v); v < 0x800 -> { body.write(0xC0 or (v shr 6)); body.write(0x80 or (v and 0x3F)) }; else -> { body.write(0xE0 or (v shr 12)); body.write(0x80 or (v shr 6 and 0x3F)); body.write(0x80 or (v and 0x3F)) } } }
            if (body.size() > 0x7FFF) throw PackException("A text of ${s.length} characters is too long to store")
            listOf(s.length, body.size()).forEach { n -> if (n > 0x7F) { write(0x80 or (n shr 8)); write(n) } else write(n) }; raw(body.toByteArray()); write(0)
        }.toByteArray()
    }
}
