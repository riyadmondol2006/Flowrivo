package com.riyadm.flowrivo.export

import java.io.ByteArrayOutputStream

/** Says what went wrong while building an app, in words the export page can show as they are. */
class PackException(message: String, cause: Throwable? = null) : Exception(message, cause)

internal fun ByteArray.u8(o: Int) = this[o].toInt() and 0xFF
internal fun ByteArray.u16(o: Int) = u8(o) or (u8(o + 1) shl 8)
internal fun ByteArray.i32(o: Int) = u16(o) or (u16(o + 2) shl 16)
internal fun ByteArray.u32(o: Int) = i32(o).toLong() and 0xFFFFFFFFL
internal fun ByteArray.put32(o: Int, v: Int) { for (i in 0..3) this[o + i] = (v shr (8 * i)).toByte() }

/** Little-endian output. Every format in an APK uses that order. */
internal class Out : ByteArrayOutputStream() {
    fun u16(v: Int) { write(v); write(v shr 8) }
    fun i32(v: Int) { u16(v); u16(v shr 16) }
    fun raw(b: ByteArray) { write(b, 0, b.size) }
    fun pad4() { while (count % 4 != 0) write(0) }
}
