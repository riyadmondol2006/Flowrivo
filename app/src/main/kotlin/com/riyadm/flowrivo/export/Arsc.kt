package com.riyadm.flowrivo.export

/**
 * The parts of resources.arsc an exported app has to change: the texts, the file each picture comes from, and the package name.
 * Values point into the string table by position, so changing a string there changes the resource, and every id stays as compiled.
 */
class Arsc(private val b: ByteArray) {
    private val poolAt = b.u16(2); private val poolSize = b.i32(poolAt + 4)
    val strings = StringPool.read(b, poolAt)
    private val pkg: Int = run { var p = poolAt + poolSize; while (p < b.size && b.u16(p) != PACKAGE) p += b.i32(p + 4); if (p >= b.size) throw PackException("The app's resources have no package"); p }
    private val names = b.copyOfRange(pkg + 12, pkg + 12 + NAME)
    val packageId = b.i32(pkg + 8)
    /** Only `getIdentifier` and `getResourcePackageName` read this. Lookups through R go by number. */
    var packageName: String
        get() = String(names, Charsets.UTF_16LE).substringBefore('\u0000')
        set(v) { if (v.length > NAME / 2 - 1) throw PackException("The package name is too long"); names.fill(0); v.toByteArray(Charsets.UTF_16LE).copyInto(names) }

    /** Table positions of every text or file path resource [id] uses, over all screen sizes and languages. Plurals and lists count too. */
    fun strings(id: Int): Set<Int> { val out = LinkedHashSet<Int>(); if (id ushr 24 == packageId) entries { type, entry, at -> if (type == (id shr 16 and 0xFF) && entry == (id and 0xFFFF)) values(at) { t, d -> if (t == Axml.STRING) out += d } }; return out }

    /** The number behind `R.type.name`. */
    fun find(type: String, name: String): Int? {
        val types = StringPool.read(b, pkg + b.i32(pkg + 268)); val keys = StringPool.read(b, pkg + b.i32(pkg + 276)); val t = (0 until types.size).firstOrNull { types[it] == type }?.plus(1) ?: return null
        var found: Int? = null; entries { ty, entry, at -> if (ty == t && found == null) { val k = if (b.u16(at + 2) and COMPACT != 0) b.u16(at) else b.i32(at + 4); if (keys[k] == name) found = packageId shl 24 or (t shl 16) or entry } }; return found
    }

    private fun entries(f: (type: Int, entry: Int, at: Int) -> Unit) {
        var p = pkg + b.u16(pkg + 2); val end = pkg + b.i32(pkg + 4)
        while (p < end) {
            if (b.u16(p) == TYPE) { val flags = b.u8(p + 9); val n = b.i32(p + 12); val start = p + b.i32(p + 16); val idx = p + b.u16(p + 2)
                for (i in 0 until n) when {
                    flags and SPARSE != 0 -> f(b.u8(p + 8), b.u16(idx + 4 * i), start + 4 * b.u16(idx + 4 * i + 2))
                    flags and SHORT != 0 -> b.u16(idx + 2 * i).let { if (it != 0xFFFF) f(b.u8(p + 8), i, start + 4 * it) }
                    else -> b.i32(idx + 4 * i).let { if (it != -1) f(b.u8(p + 8), i, start + it) }
                } }
            p += b.i32(p + 4)
        }
    }
    private fun values(at: Int, f: (type: Int, data: Int) -> Unit) { val flags = b.u16(at + 2)
        when { flags and COMPACT != 0 -> f(flags shr 8, b.i32(at + 4)); flags and COMPLEX != 0 -> { val o = at + b.u16(at); for (i in 0 until b.i32(at + 12)) f(b.u8(o + 12 * i + 7), b.i32(o + 12 * i + 8)) }; else -> { val o = at + b.u16(at); f(b.u8(o + 3), b.i32(o + 4)) } }
    }

    fun write(): ByteArray {
        val pool = strings.write(); val o = Out(); o.write(b, 0, poolAt); o.raw(pool); val shift = pool.size - poolSize; o.write(b, poolAt + poolSize, b.size - poolAt - poolSize)
        return o.toByteArray().also { it.put32(4, it.size); names.copyInto(it, pkg + shift + 12) }
    }
    private companion object { const val PACKAGE = 0x0200; const val TYPE = 0x0201; const val NAME = 256; const val SPARSE = 1; const val SHORT = 2; const val COMPLEX = 1; const val COMPACT = 8 }
}
