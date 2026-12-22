package com.riyadm.flowrivo.export

import java.io.File
import java.io.RandomAccessFile
import java.util.zip.CRC32
import java.util.zip.Deflater
import java.util.zip.Inflater

/** Reads a ZIP without unpacking it, so most of an APK can be copied in its compressed form. */
class ZipIn(file: File) : AutoCloseable {
    class Entry(val name: String, val method: Int, val crc: Int, val packed: Int, val size: Int, val time: Int, val attrs: Int, internal val header: Long)
    private val f = RandomAccessFile(file, "r")
    val entries: List<Entry>
    init {
        val tail = ByteArray(minOf(f.length(), 65557L).toInt()); f.seek(f.length() - tail.size); f.readFully(tail)
        val e = (tail.size - 22 downTo 0).firstOrNull { tail.i32(it) == 0x06054b50 } ?: throw PackException("That isn't an APK")
        val n = tail.u16(e + 10); val cd = ByteArray(tail.i32(e + 12)); f.seek(tail.u32(e + 16)); f.readFully(cd); var p = 0
        entries = List(n) { if (cd.i32(p) != 0x02014b50) throw PackException("The APK's file list is damaged"); val nl = cd.u16(p + 28); Entry(String(cd, p + 46, nl, Charsets.UTF_8), cd.u16(p + 10), cd.i32(p + 16), cd.i32(p + 20), cd.i32(p + 24), cd.i32(p + 12), cd.i32(p + 38), cd.u32(p + 42)).also { p += 46 + nl + cd.u16(p + 30) + cd.u16(p + 32) } }
    }
    private val byName = entries.associateBy { it.name }
    operator fun get(name: String) = byName[name]
    /** Moves to the packed bytes of [e]; the header in front of them has its own length. */
    private fun seek(e: Entry) { val h = ByteArray(30); f.seek(e.header); f.readFully(h); if (h.i32(0) != 0x04034b50) throw PackException("\"${e.name}\" is damaged inside the APK"); f.seek(e.header + 30 + h.u16(26) + h.u16(28)) }
    fun packed(e: Entry, buf: ByteArray, sink: (ByteArray, Int) -> Unit) { seek(e); var left = e.packed; while (left > 0) { val n = minOf(left, buf.size); f.readFully(buf, 0, n); sink(buf, n); left -= n } }
    fun read(name: String): ByteArray { val e = byName[name] ?: throw PackException("The APK has no $name"); seek(e); val raw = ByteArray(e.packed).also { f.readFully(it) }; if (e.method == 0) return raw
        val i = Inflater(true); return try { i.setInput(raw); ByteArray(e.size).also { var o = 0; while (o < it.size) { val n = i.inflate(it, o, it.size - o); if (n <= 0) throw PackException("$name is damaged inside the APK"); o += n } } } finally { i.end() } }
    override fun close() = f.close()
}

/** Writes an APK-shaped ZIP: stored files start on 4-byte boundaries, native libraries on 16 KB pages. */
class ZipOut(file: File) : AutoCloseable {
    private val out = file.outputStream().buffered(1 shl 16)
    private val list = Out(); private var count = 0; private var at = 0L; private val names = HashSet<String>()

    private fun head(name: String, method: Int, crc: Int, packed: Int, size: Int, time: Int, attrs: Int) {
        if (!names.add(name)) throw PackException("\"$name\" is in the APK twice"); val n = name.toByteArray(); val start = at + 30 + n.size
        val align = if (method != 0) 1 else if (name.endsWith(".so")) PAGE else 4
        // The padding is a proper extra field, 0xD935, which records the alignment for later tools.
        val pad = if (start % align == 0L) 0 else 6 + ((align - (start + 6) % align) % align).toInt()
        val common = Out().apply { u16(if (method == 0) 10 else 20); u16(if (n.any { it < 0 }) 0x800 else 0); u16(method); i32(time); i32(crc); i32(packed); i32(size); u16(n.size) }.toByteArray()
        put(Out().apply { i32(0x04034b50); raw(common); u16(pad); raw(n); if (pad > 0) { u16(0xD935); u16(pad - 4); u16(align); raw(ByteArray(pad - 6)) } }.toByteArray())
        list.apply { i32(0x02014b50); u16(20); raw(common); u16(0); u16(0); u16(0); u16(0); i32(attrs); i32((at - 30 - n.size - pad).toInt()); raw(n) }; count++
    }
    private fun put(b: ByteArray, n: Int = b.size) { out.write(b, 0, n); at += n }
    private val buf = ByteArray(1 shl 16)
    fun copy(from: ZipIn, e: ZipIn.Entry) { head(e.name, e.method, e.crc, e.packed, e.size, e.time, e.attrs); from.packed(e, buf, ::put) }
    fun add(name: String, data: ByteArray, store: Boolean = false) {
        val crc = CRC32().apply { update(data) }.value.toInt(); val packed = if (store) data else Deflater(9, true).run { setInput(data); finish(); val o = Out(); while (!finished()) o.write(buf, 0, deflate(buf)); end(); o.toByteArray() }
        head(name, if (store) 0 else 8, crc, packed.size, data.size, TIME, 0); put(packed)
    }
    override fun close() { try { val start = at; put(list.toByteArray()); put(Out().apply { i32(0x06054b50); u16(0); u16(0); u16(count); u16(count); i32(list.size()); i32(start.toInt()); u16(0) }.toByteArray()) } finally { out.close() } }
    /** 1 January 1981, the date Android's own tools write. */
    private companion object { const val PAGE = 16384; const val TIME = 0x02210000 }
}
