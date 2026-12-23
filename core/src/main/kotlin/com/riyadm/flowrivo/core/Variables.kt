package com.riyadm.flowrivo.core

import kotlinx.serialization.json.*
import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.util.TreeMap

/**
 * Names containing a capital letter are global and persist; all-lowercase names belong to one task run.
 * `%list1`, `%list2`… are the elements of array `%list`.
 */
interface VarStore {
    fun get(name: String): String?
    fun set(name: String, value: String?)
    fun array(name: String): Map<Int, String>
    fun setArray(name: String, values: List<String>?)
    fun names(): Set<String>
}

fun isGlobalName(name: String) = name.any { it.isUpperCase() }
fun cleanName(raw: String) = raw.trim().removePrefix("%")
val VAR_NAME = Regex("[A-Za-z][A-Za-z0-9_]*")

open class MemoryVarStore(initial: Map<String, String> = emptyMap()) : VarStore {
    private val scalars = LinkedHashMap<String, String>()
    private val arrays = LinkedHashMap<String, TreeMap<Int, String>>()
    private val watchers = java.util.concurrent.CopyOnWriteArrayList<(String) -> Unit>()

    /** Tells [f] the name after every change, `list()` when a whole list was replaced. Call what comes back to stop. */
    open fun watch(f: (String) -> Unit): () -> Unit { watchers += f; return { watchers -= f } }

    init { initial.forEach { (k, v) -> putRaw(k, v) } }

    private fun split(name: String): Pair<String, Int>? {
        val base = name.trimEnd { it.isDigit() }
        if (base.isEmpty() || base.length == name.length) return null
        val n = name.substring(base.length).toIntOrNull() ?: return null
        return if (n >= 1) base to n else null
    }

    private fun putRaw(name: String, value: String?) {
        val el = split(name)
        if (el != null) {
            if (value == null) arrays[el.first]?.let { it.remove(el.second); if (it.isEmpty()) arrays.remove(el.first) }
            else arrays.getOrPut(el.first) { TreeMap() }[el.second] = value
        } else if (value == null) scalars.remove(name) else scalars[name] = value
    }

    @Synchronized override fun get(name: String): String? {
        scalars[name]?.let { return it }
        val el = split(name) ?: return null
        return arrays[el.first]?.get(el.second)
    }
    override fun set(name: String, value: String?) { synchronized(this) { putRaw(name, value) }; watchers.forEach { it(name) } }
    @Synchronized override fun array(name: String): Map<Int, String> = arrays[name]?.let { TreeMap(it) } ?: emptyMap()
    override fun setArray(name: String, values: List<String>?) {
        synchronized(this) {
            if (values.isNullOrEmpty()) arrays.remove(name)
            else arrays[name] = TreeMap<Int, String>().apply { values.forEachIndexed { i, v -> put(i + 1, v) } }
        }
        watchers.forEach { it("$name()") }
    }
    @Synchronized override fun names(): Set<String> = LinkedHashSet<String>().apply { addAll(scalars.keys); addAll(arrays.keys.map { "$it()" }) }
    @Synchronized open fun snapshot(): Map<String, String> = LinkedHashMap<String, String>().apply {
        putAll(scalars)
        arrays.forEach { (n, m) -> m.forEach { (i, v) -> put("$n$i", v) } }
    }
    @Synchronized fun clearAll() { scalars.clear(); arrays.clear() }
}

/**
 * What a task started from a screen works with when that screen shares its variables. [about] says what was touched and belongs to
 * this one run. Everything else is [shared] with the task that opened the screen, so both see each change at once.
 */
class SharedVars(private val shared: MemoryVarStore, private val about: Map<String, String>) : MemoryVarStore(about) {
    override fun get(name: String): String? = if (name in about) super.get(name) else shared.get(name)
    override fun set(name: String, value: String?) = if (name in about) super.set(name, value) else shared.set(name, value)
    override fun array(name: String): Map<Int, String> = shared.array(name)
    override fun setArray(name: String, values: List<String>?) = shared.setArray(name, values)
    override fun names(): Set<String> = shared.names() + super.names()
    override fun watch(f: (String) -> Unit): () -> Unit { val a = shared.watch(f); val b = super.watch(f); return { a(); b() } }
    override fun snapshot(): Map<String, String> = shared.snapshot() + super.snapshot()
}

/**
 * Task-local variables over shared globals over read-only built-ins such as `%BATT`.
 * [own] has what every task knows about itself, such as `%caller1`. A task that sets one of those names itself gets its own value.
 */
class ScopedVars(
    val locals: MemoryVarStore,
    private val globals: VarStore,
    private val builtin: (String) -> String? = { null },
    private val own: VarStore? = null,
) : VarStore {
    private fun target(name: String) = if (isGlobalName(name)) globals else locals
    override fun get(name: String): String? = target(name).get(name) ?: if (isGlobalName(name)) builtin(name) else own?.get(name)
    override fun set(name: String, value: String?) = target(name).set(name, value)
    override fun array(name: String) = target(name).array(name).ifEmpty { if (isGlobalName(name)) emptyMap() else own?.array(name).orEmpty() }
    override fun setArray(name: String, values: List<String>?) = target(name).setArray(name, values)
    override fun names() = locals.names() + globals.names()
}

/** Replaces `%references` in text. Anything that isn't set is left exactly as written. [write] can dress up each value first. */
class Expander(private val vars: VarStore, private val write: ((String) -> String)? = null) {

    fun expand(text: String): String = expand(text, 0, Int.MAX_VALUE)

    /** [depth] counts references inside references. Text from a message or web page can nest them without end. */
    private fun expand(text: String, depth: Int, limit: Int): String {
        if ('%' !in text) return text
        val out = StringBuilder(text.length + 16)
        var i = 0
        while (i < text.length) {
            if (out.length > limit) { out.append(text, i, text.length); break }
            val c = text[i]
            if (c == '\\') {
                // Only backslashes right before a % mean anything: \%name stays as it is, and \\%name is a backslash and then the value.
                var n = i; while (n < text.length && text[n] == '\\') n++
                val slashes = n - i
                if (text.getOrNull(n) != '%') { out.append(text, i, n); i = n } else { repeat(slashes / 2) { out.append(c) }; if (slashes % 2 == 1) { out.append('%'); i = n + 1 } else i = n }
                continue
            }
            if (c != '%') { out.append(c); i++; continue }
            val r = reference(text, i, depth)
            if (r == null) { out.append(c); i++ } else { out.append(if (write != null && depth == 0) write.invoke(r.value) else r.value).append(r.rest); i = r.end }
        }
        return out.toString()
    }

    /** Expands until nothing changes, for variables that hold other references. */
    fun expandDeep(text: String, limit: Int = 8): String {
        var cur = text
        repeat(limit) { val next = expand(cur, 0, DEEP_LIMIT); if (next == cur || next.length > DEEP_LIMIT) return next; cur = next }
        return cur
    }

    /**
     * A reference that ends at [end]. [rest] is text after the value that has been expanded on the way.
     * Every branch below hands back what it has already expanded, even when the name isn't set: reading it again at
     * each level would double the work per level, and thirty nested brackets would never finish.
     */
    private class Ref(val value: String, val end: Int, val rest: String = "")

    private fun reference(t: String, at: Int, depth: Int): Ref? {
        if (depth > MAX_DEPTH) return null
        // %%name reads the variable whose name is stored in %name
        if (t.getOrNull(at + 1) == '%') {
            val inner = reference(t, at + 1, depth + 1) ?: return null
            return Ref(vars.get(cleanName(inner.value)) ?: "%${inner.value}", inner.end, inner.rest)
        }
        val m = VAR_NAME.matchAt(t, at + 1) ?: return null
        val name = m.value
        val end = at + 1 + name.length
        if (t.getOrNull(end) == '(') {
            val (spec, stop) = brackets(t, end, depth) ?: return null
            return Ref(Lists.pick(vars.array(name), spec) ?: "%$name($spec)", stop)
        }
        return structured(name, t, end, depth) ?: vars.get(name)?.let { Ref(it, end) }
    }
    /** The expanded text inside the round brackets that open at [at], and where they end. */
    private fun brackets(t: String, at: Int, depth: Int): Pair<String, Int>? {
        if (t.getOrNull(at) != '(') return null
        val close = matching(t, at, '(', ')') ?: return null
        return expand(t.substring(at + 1, close), depth + 1, Int.MAX_VALUE) to close + 1
    }

    /** The items, when [text] is nothing but a reference to several of them: `%list()`, `%list(2:4)`, `%json.people()`. Values with commas stay whole. */
    fun items(text: String): List<String>? {
        val t = text.trim(); val m = (if (t.startsWith("%")) VAR_NAME.matchAt(t, 1) else null) ?: return null
        if (!t.endsWith(")")) return null
        val end = 1 + m.value.length
        if (t[end] == '(') {
            val (spec, stop) = brackets(t, end, 0) ?: return null; if (stop != t.length) return null
            val a = vars.array(m.value)
            return if (a.isEmpty() && vars.get(m.value) != null) null else Lists.select(a, spec)
        }
        val open = t.lastIndexOf('('); val base = vars.get(m.value) ?: return null; if (open < end) return null
        val path = expand(t.substring(end, open)).let { if (it.startsWith("[") && it.endsWith("]")) it.substring(1, it.length - 1) else if (it.startsWith(".")) it.drop(1) else return null }
        return Structured.list(base, path, null, true)?.let { Lists.select(Lists.numbered(it), expand(t.substring(open + 1, t.length - 1))) }
    }

    private fun matching(t: String, open: Int, o: Char, c: Char): Int? {
        var depth = 0
        for (i in open until t.length) {
            if (t[i] == o) depth++ else if (t[i] == c && --depth == 0) return i
        }
        return null
    }

    /**
     * `%json.user.name`, `%json[user.name]`, `%html[div.price]`, `%csv.Email`: the first match.
     * With brackets behind it, `%json.items()` or `%csv.Email(#)`, all of them, as if it were a list.
     */
    private fun structured(name: String, t: String, end: Int, depth: Int): Ref? {
        val next = t.getOrNull(end); val at = end - name.length - 1
        if (next != '.' && next != '[') return null
        val base = vars.get(name) ?: return null
        val looks = base.trimStart().firstOrNull() ?: return null
        if (next == '[') {
            val close = matching(t, end, '[', ']') ?: return null
            val path = expand(t.substring(end + 1, close), depth + 1, Int.MAX_VALUE)
            var stop = close + 1
            var attr: String? = null
            if (t.startsWith("=:=", stop)) {
                val am = Regex("[A-Za-z][A-Za-z0-9_-]*").matchAt(t, stop + 3)
                if (am != null) { attr = am.value; stop = stop + 3 + am.value.length }
            }
            return found(base, path, attr, t, at, stop, depth) ?: if (Structured.isJson(base)) Ref("%$name[$path]", close + 1) else Ref(base, close + 1, "[$path]")
        }
        if (looks !in "{[<" && '\n' !in base) return null
        // Longest dotted path that resolves wins, so "%page.title.txt" still keeps its ".txt".
        val m = DOTTED.matchAt(t, end) ?: return null
        var path = m.value
        while (path.isNotEmpty()) {
            found(base, path.drop(1), null, t, at, end + path.length, depth)?.let { return it }
            path = path.substring(0, path.lastIndexOf('.'))
        }
        // JSON without that name in it. Left as written, so "is set" can tell.
        return if (Structured.isJson(base)) Ref(t.substring(at, end + m.value.length), end + m.value.length) else null
    }
    private fun found(base: String, path: String, attr: String?, t: String, at: Int, stop: Int, depth: Int): Ref? {
        // "items(2)" inside the path picks for itself. Otherwise brackets may follow it.
        val inner = Regex("(.*)\\((\\d*)\\)").matchEntire(path)
        if (inner != null) return Structured.list(base, inner.groupValues[1], attr, true)?.let { Lists.pick(Lists.numbered(it), inner.groupValues[2]) ?: if (inner.groupValues[2].isEmpty()) "" else null }?.let { Ref(it, stop) }
        val many = t.getOrNull(stop) == '('
        val l = Structured.list(base, path, attr, many) ?: return null
        if (!many) return l.firstOrNull()?.let { Ref(it, stop) }
        val (spec, after) = brackets(t, stop, depth) ?: return l.firstOrNull()?.let { Ref(it, stop) }
        return Ref(Lists.pick(Lists.numbered(l), spec) ?: if (l.isEmpty() && spec.isBlank()) "" else "${t.substring(at, stop)}($spec)", after)
    }

    private companion object { const val MAX_DEPTH = 40; const val DEEP_LIMIT = 5_000_000; val DOTTED = Regex("(?:\\.[A-Za-z_][A-Za-z0-9_-]*(?:\\(\\d*\\)(?=\\.[A-Za-z_]))?)+") }
}

/** Reads values out of JSON, HTML, XML and CSV text. */
object Structured {
    /** Stands for the whole thing, for JSON that is a list at the top: `%json[=:=root=:=]()`. */
    private const val ROOT = "=:=root=:="

    /** Everything at [path], or null when there's nothing there. A path that ends in `()` takes lists apart into their items. */
    fun all(text: String, path: String, attr: String? = null): List<String>? =
        if (path.endsWith("()")) list(text, path.dropLast(2), attr, true)?.ifEmpty { null } else list(text, path, attr, false)?.ifEmpty { null }

    /** [spread] takes lists apart, which can leave an empty one. */
    fun list(text: String, path: String, attr: String?, spread: Boolean): List<String>? {
        val s = text.trimStart()
        return when {
            s.startsWith("{") || s.startsWith("[") -> json(text, path, spread)
            s.startsWith("<") -> markup(text, path, attr)
            '\n' in s || ',' in s -> csv(text, path)
            else -> null
        }
    }

    fun json(text: String, path: String): List<String>? = if (path.endsWith("()")) json(text, path.dropLast(2), true)?.ifEmpty { null } else json(text, path, false)
    private fun json(text: String, path: String, spread: Boolean): List<String>? {
        val root = parsed(text) ?: return null
        val hit = if (path == ROOT || path.isEmpty()) listOf(root) else {
            val parts = path.split('.').filter { it.isNotEmpty() }
            walk(listOf(root), parts).ifEmpty { if (parts.size == 1) deep(root, parts[0]) else emptyList() }.ifEmpty { return null }
        }
        return hit.flatMap { if (spread && it is JsonArray) it else listOf(it) }.map(::text)
    }
    /** A loop often reads the same JSON over and over, so the last one is kept. */
    @Volatile private var kept: Pair<String, JsonElement?>? = null
    private fun parsed(text: String): JsonElement? { kept?.let { if (it.first == text) return it.second }; return runCatching { Json.parseToJsonElement(text) }.getOrNull().also { kept = text to it } }

    fun isJson(text: String) = text.trimStart().let { it.startsWith("{") || it.startsWith("[") } && parsed(text) != null

    private val SEG = Regex("(.*?)(?:\\((\\d*)\\))?")
    private fun walk(from: List<JsonElement>, parts: List<String>): List<JsonElement> {
        var cur = from
        for (p in parts) {
            val m = SEG.matchEntire(p) ?: return emptyList()
            val key = m.groupValues[1]
            cur = cur.flatMap { el ->
                when {
                    key.isEmpty() -> listOf(el)
                    el is JsonObject -> listOfNotNull(el[key])
                    el is JsonArray && key.toIntOrNull() != null -> listOfNotNull(el.getOrNull(key.toInt()))
                    el is JsonArray -> el.mapNotNull { (it as? JsonObject)?.get(key) }
                    else -> emptyList()
                }
            }
            if (p.endsWith(")")) {
                val n = m.groupValues[2].toIntOrNull()
                cur = cur.flatMap { el -> if (el is JsonArray) (if (n == null) el else listOfNotNull(el.getOrNull(n - 1))) else listOf(el) }
            }
        }
        return cur.filter { it !is JsonNull }
    }
    /** A single name is looked for at any depth. Whatever is inside a match isn't searched again. */
    private fun deep(el: JsonElement, key: String): List<JsonElement> {
        val bare = SEG.matchEntire(key)?.groupValues?.get(1) ?: key
        return when (el) {
            is JsonObject -> if (el[bare].let { it != null && it !is JsonNull }) walk(listOf(el), listOf(key)) else el.values.flatMap { deep(it, key) }
            is JsonArray -> el.flatMap { deep(it, key) }
            else -> emptyList()
        }
    }
    private fun text(e: JsonElement) = if (e is JsonPrimitive) e.content else e.toString()

    private fun markup(text: String, path: String, attribute: String?): List<String>? {
        val isHtml = Regex("<!doctype html|<html|<body|<div|<p[ >]", RegexOption.IGNORE_CASE).containsMatchIn(text.take(2000))
        val doc = if (isHtml) Jsoup.parse(text) else Jsoup.parse(text, "", Parser.xmlParser())
        if (path == ROOT) return listOf(text)
        val attr = attribute ?: path.substringAfter("=:=", "").ifEmpty { null }
        // Square and round brackets already mean something in a reference, so {a=b} and «2» can stand in for them.
        val query = path.substringBefore("=:=").replace('{', '[').replace('}', ']').replace('«', '(').replace('»', ')')
        val q = query.replace('.', if (isHtml || '[' in query || '#' in query) '.' else ' ')
        val els = runCatching { doc.select(q) }.getOrNull() ?: return null
        return els.map { when (attr) { null, "text" -> it.text(); "html" -> it.outerHtml(); else -> it.attr(attr) } }.filter { it.isNotEmpty() }.ifEmpty { null }
    }

    fun csvRows(text: String): List<List<String>> {
        val sep = listOf(',', ';', '\t').maxBy { s -> text.lineSequence().firstOrNull().orEmpty().count { it == s } }
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        fun endCell() { row.add(cell.toString()); cell.clear() }
        while (i < text.length) {
            val c = text[i]
            when {
                quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                !quoted && c == sep -> endCell()
                !quoted && c == '\n' -> { endCell(); rows.add(row); row = ArrayList() }
                !quoted && c == '\r' -> Unit
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { endCell(); rows.add(row) }
        return rows
    }

    private fun csv(text: String, column: String): List<String>? {
        val rows = csvRows(text)
        val head = rows.firstOrNull() ?: return null
        // "sheet.Email" works too, so a path copied from JSON still finds its column.
        val m = SEG.matchEntire(column) ?: return null; val want = m.groupValues[1].trim()
        val i = head.indexOfFirst { it.trim().equals(want, ignoreCase = true) }.let { x -> if (x >= 0) x else head.indexOfFirst { it.trim().equals(want.substringAfterLast('.'), ignoreCase = true) } }
        if (i < 0) return null
        val col = rows.drop(1).mapNotNull { it.getOrNull(i) }
        val n = m.groupValues[2].toIntOrNull()
        return if (n == null) col else listOfNotNull(col.getOrNull(n - 1))
    }
}
