package com.riyadm.flowrivo.export

/** One attribute. [res] is the framework's number for [name]; zero when it has none, as with `package`. */
class XmlAttr(val ns: String?, val name: String, val res: Int, var type: Int, var data: Int, var raw: String?) {
    val text: String? get() = if (type == Axml.STRING) raw else null
    fun set(s: String) { type = Axml.STRING; data = 0; raw = s }
    fun set(n: Int) { type = Axml.INT; data = n; raw = null }
    fun set(b: Boolean) { type = Axml.BOOL; data = if (b) -1 else 0; raw = null }
}
sealed interface XmlNode
class XmlText(val text: String, val line: Int, val type: Int, val data: Int) : XmlNode
class XmlSpace(val prefix: String, val uri: String, val line: Int, val endLine: Int)
class XmlElement(val name: String, val ns: String? = null, val line: Int = 0, var endLine: Int = line, val spaces: List<XmlSpace> = emptyList(), val attrs: MutableList<XmlAttr> = ArrayList(), val children: MutableList<XmlNode> = ArrayList()) : XmlNode {
    val elements get() = children.filterIsInstance<XmlElement>()
    fun all(): Sequence<XmlElement> = sequence { yield(this@XmlElement); elements.forEach { yieldAll(it.all()) } }
    /** An `android:` attribute by its framework number. */
    fun attr(res: Int) = attrs.firstOrNull { it.res == res && res != 0 }
    fun plain(name: String) = attrs.firstOrNull { it.name == name && it.ns == null }
    fun drop(vararg res: Int) { attrs.removeAll { it.res in res && it.res != 0 } }
    fun drop(vararg names: String) { attrs.removeAll { it.name in names } }
    /** Android walks attributes and their numbers side by side, so new ones go in by number. */
    fun put(name: String, res: Int): XmlAttr = attr(res) ?: XmlAttr(Axml.ANDROID, name, res, Axml.STRING, 0, "").also { a -> val i = attrs.indexOfFirst { it.res == 0 || Integer.compareUnsigned(it.res, res) > 0 }; attrs.add(if (i < 0) attrs.size else i, a) }
}

/** Android's compiled XML, read into a tree that can be changed and written back. */
class Axml(val root: XmlElement, val utf8: Boolean) {
    fun write(): ByteArray {
        // Numbered attribute names must open the string table, in the order of the number table.
        val named = LinkedHashMap<Pair<String, Int>, Int>(); root.all().flatMap { it.attrs }.filter { it.res != 0 }.map { it.name to it.res }.distinct().sortedWith { a, b -> Integer.compareUnsigned(a.second, b.second) }.forEach { named[it] = named.size }
        val strings = named.keys.mapTo(ArrayList()) { it.first }; val index = HashMap<String, Int>(); fun id(s: String?) = if (s == null) -1 else index.getOrPut(s) { strings += s; strings.size - 1 }
        val body = Out()
        fun chunk(type: Int, line: Int, f: Out.() -> Unit) { val b = Out().apply(f).toByteArray(); body.u16(type); body.u16(16); body.i32(16 + b.size); body.i32(line); body.i32(-1); body.raw(b) }
        fun emit(n: XmlNode) { when (n) {
            is XmlText -> chunk(TEXT, n.line) { i32(id(n.text)); u16(8); write(0); write(n.type); i32(if (n.type == STRING) id(n.text) else n.data) }
            is XmlElement -> {
                n.spaces.forEach { s -> chunk(NS_START, s.line) { i32(id(s.prefix)); i32(id(s.uri)) } }
                chunk(START, n.line) {
                    fun at(f: (XmlAttr) -> Boolean) = n.attrs.indexOfFirst(f) + 1
                    i32(id(n.ns)); i32(id(n.name)); u16(20); u16(20); u16(n.attrs.size); u16(at { it.res == 0x010100D0 }); u16(at { it.ns == null && it.name == "class" }); u16(at { it.ns == null && it.name == "style" })
                    n.attrs.forEach { a -> i32(id(a.ns)); i32(if (a.res != 0) named.getValue(a.name to a.res) else id(a.name)); i32(id(a.raw)); u16(8); write(0); write(a.type); i32(if (a.type == STRING) id(a.raw.orEmpty()) else a.data) }
                }
                n.children.forEach(::emit); chunk(END, n.endLine) { i32(id(n.ns)); i32(id(n.name)) }
                n.spaces.asReversed().forEach { s -> chunk(NS_END, s.endLine) { i32(id(s.prefix)); i32(id(s.uri)) } }
            }
        } }
        emit(root)
        val pool = StringPool(strings, utf8).write(); val size = 8 + pool.size + (8 + 4 * named.size) + body.size()
        return Out().apply { u16(XML); u16(8); i32(size); raw(pool); u16(IDS); u16(8); i32(8 + 4 * named.size); named.keys.forEach { i32(it.second) }; raw(body.toByteArray()) }.toByteArray()
    }

    companion object {
        const val ANDROID = "http://schemas.android.com/apk/res/android"
        const val REF = 0x01; const val STRING = 0x03; const val INT = 0x10; const val BOOL = 0x12
        private const val XML = 0x0003; private const val IDS = 0x0180; private const val NS_START = 0x0100; private const val NS_END = 0x0101; private const val START = 0x0102; private const val END = 0x0103; private const val TEXT = 0x0104

        fun read(b: ByteArray): Axml {
            if (b.size < 8 || b.u16(0) != XML) throw PackException("That isn't compiled Android XML")
            lateinit var pool: StringPool; var ids = IntArray(0); fun str(i: Int) = if (i < 0) null else pool[i]
            var root: XmlElement? = null; val open = ArrayDeque<XmlElement>(); val waiting = ArrayList<Triple<String, String, Int>>()
            // Closing lines for namespaces arrive after the element they belong to.
            val spaces = HashMap<XmlElement, MutableList<XmlSpace>>(); var closed: XmlElement? = null; var closing = 0
            var p = b.u16(2); val end = minOf(b.size, b.i32(4))
            while (p + 8 <= end) {
                val size = b.i32(p + 4); if (size < 8 || p + size > end) throw PackException("The compiled XML is cut short"); val line = if (b.u16(p + 2) >= 16) b.i32(p + 8) else 0; val x = p + b.u16(p + 2)
                when (b.u16(p)) {
                    StringPool.TYPE -> pool = StringPool.read(b, p)
                    IDS -> ids = IntArray((size - b.u16(p + 2)) / 4) { b.i32(x + 4 * it) }
                    NS_START -> waiting += Triple(str(b.i32(x)).orEmpty(), str(b.i32(x + 4)).orEmpty(), line)
                    NS_END -> closed?.let { e -> val l = spaces.getValue(e); val i = l.size - 1 - closing++; if (i >= 0) l[i] = l[i].let { XmlSpace(it.prefix, it.uri, it.line, line) } }
                    START -> {
                        val at = x + b.u16(x + 8); val each = b.u16(x + 10); val attrs = (0 until b.u16(x + 12)).mapTo(ArrayList()) { i -> val o = at + i * each; val n = b.i32(o + 4); val type = b.u8(o + 15); val data = b.i32(o + 16); XmlAttr(str(b.i32(o)), pool[n], ids.getOrElse(n) { 0 }, type, if (type == STRING) 0 else data, if (type == STRING) str(data) else str(b.i32(o + 8))) }
                        val own = waiting.mapTo(ArrayList()) { XmlSpace(it.first, it.second, it.third, it.third) }; waiting.clear()
                        val e = XmlElement(pool[b.i32(x + 4)], str(b.i32(x)), line, line, own, attrs); spaces[e] = own; open.lastOrNull()?.children?.add(e); if (root == null) root = e; open.addLast(e)
                    }
                    END -> { closed = open.removeLast().also { it.endLine = line }; closing = 0 }
                    TEXT -> open.lastOrNull()?.children?.add(XmlText(str(b.i32(x)).orEmpty(), line, b.u8(x + 7), b.i32(x + 8)))
                }
                p += size
            }
            return Axml(root ?: throw PackException("The compiled XML is empty"), pool.utf8)
        }
    }
}
