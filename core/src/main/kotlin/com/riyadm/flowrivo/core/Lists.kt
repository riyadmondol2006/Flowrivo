package com.riyadm.flowrivo.core

import kotlinx.serialization.json.*

/** What can stand between the brackets of `%list(…)`. Lists and values read out of JSON, HTML and CSV share it. */
internal object Lists {
    /** Text for `%list(spec)`, or null when it names nothing, which leaves the reference as written. */
    fun pick(a: Map<Int, String>, spec: String): String? {
        if (spec.startsWith("+")) {
            // "+, " joins with a comma and a space. "+; +2:4" joins only some of them.
            val rest = spec.drop(1); val cut = rest.lastIndexOf('+')
            if (cut > 0) select(a, rest.substring(cut + 1).trim())?.let { return it.joinToString(CoreActions.expandNewline(rest.substring(0, cut))) }
            return if (a.isEmpty()) null else a.values.joinToString(CoreActions.expandNewline(rest))
        }
        val s = spec.trim()
        return when {
            s == "#" -> a.size.toString()
            s == "#>" -> (a.keys.minOrNull() ?: 0).toString()
            s == "#<" -> (a.keys.maxOrNull() ?: 0).toString()
            s.startsWith("#?") -> find(a, s.drop(2)).keys.joinToString(",").ifEmpty { "0" }
            a.isEmpty() -> null
            s == "*" || s == "$" -> a.values.random()
            s == ">" -> a[a.keys.min()]
            s == "<" -> a[a.keys.max()]
            else -> select(a, s)?.joinToString(",") ?: run {
                val i = s.toIntOrNull() ?: Maths.evalOrNull(s)?.toInt() ?: return null
                a[i] ?: if (i < 0) a[a.keys.max() + 1 + i] else null
            }
        }
    }

    /** The items [spec] stands for when it can mean several: `:`, `2:4`, `1,3,5` or `$?pattern`. Null when it means one thing. */
    fun select(a: Map<Int, String>, spec: String): List<String>? {
        val s = spec.trim()
        return when {
            s.isEmpty() || s == ":" -> a.values.toList()
            s.startsWith("$?") -> find(a, s.drop(2)).values.toList()
            s.startsWith("?") -> find(a, s.drop(1)).values.toList()
            ',' in s -> s.split(',').map { it.trim().toIntOrNull() ?: return null }.mapNotNull { a[it] }
            ':' in s -> {
                fun end(t: String) = if (t.isBlank()) null else t.trim().toIntOrNull() ?: Maths.evalOrNull(t)?.toInt()
                val lo = end(s.substringBefore(':')); val hi = end(s.substringAfter(':'))
                a.filterKeys { (lo == null || it >= lo) && (hi == null || it <= hi) }.values.toList()
            }
            else -> null
        }
    }

    private fun find(a: Map<Int, String>, p: String): Map<Int, String> {
        val rx = if (p.startsWith("~R")) Regex(p.drop(2)) else null
        return a.filterValues { v -> rx?.containsMatchIn(v) ?: Matching.matches(p, v) }
    }
    fun numbered(l: List<String>): Map<Int, String> = java.util.TreeMap<Int, String>().apply { l.forEachIndexed { i, v -> put(i + 1, v) } }
}

/** One item of a list. [json] is there when it came out of JSON, so an item nobody touches keeps its kind: "12" stays text. */
class Item(val text: String, val json: JsonElement? = null)

/** Reads and writes inside JSON held by a variable: `data.name`, `data[some key]`, `data.spots(2).name`. Lists count from 1. */
object JsonEdit {
    private const val MAX_INDEX = 100_000
    sealed interface Part { data class Key(val name: String) : Part; data class Index(val n: Int) : Part }

    /** Splits a target into the variable and the way into it, or null when it's a plain name. */
    fun split(target: String): Pair<String, List<Part>>? {
        val m = VAR_NAME.matchAt(target, 0) ?: return null
        var i = m.value.length; if (i == target.length) return null
        val parts = ArrayList<Part>()
        while (i < target.length) when (target[i]) {
            '.' -> { val k = KEY.matchAt(target, i + 1) ?: return null; parts += Part.Key(k.value); i += k.value.length + 1 }
            '[' -> { val e = target.indexOf(']', i); if (e < i + 2) return null; inside(target.substring(i + 1, e), parts) ?: return null; i = e + 1 }
            '(' -> { val e = target.indexOf(')', i); if (e < 0) return null; val n = target.substring(i + 1, e).trim(); parts += Part.Index(n.toIntOrNull() ?: Maths.evalOrNull(n)?.toInt() ?: return null); i = e + 1 }
            else -> return null
        }
        return m.value to parts
    }
    private val KEY = Regex("[A-Za-z0-9_][A-Za-z0-9_-]*"); private val COUNTED = Regex("(.*?)\\((\\d+)\\)")
    /** What stands between square brackets: names, each with a place in a list behind it if need be, or the whole thing. */
    private fun inside(text: String, to: ArrayList<Part>): Unit? {
        if (text == Structured.ROOT) return Unit
        text.split('.').forEach { p -> if (p.isEmpty()) return null; val m = COUNTED.matchEntire(p); if (m == null) to += Part.Key(p) else { if (m.groupValues[1].isNotEmpty()) to += Part.Key(m.groupValues[1]); to += Part.Index(m.groupValues[2].toIntOrNull() ?: return null) } }
        return Unit
    }

    private const val NOT_JSON = "That variable doesn't hold JSON, so there's nothing inside it"
    private fun root(json: String, sorry: String): JsonElement {
        val r = if (json.isBlank()) JsonNull else try { Json.parseToJsonElement(json) } catch (e: Exception) { throw StepFailure(sorry) }
        if (r is JsonPrimitive && r !is JsonNull) throw StepFailure(sorry)
        return r
    }
    private fun at(from: JsonElement, path: List<Part>): JsonElement? = path.fold(from as JsonElement?) { el, p -> when (p) {
        is Part.Key -> (el as? JsonObject)?.get(p.name) ?: (el as? JsonArray)?.let { l -> p.name.toIntOrNull()?.let { l.getOrNull(it) } }
        is Part.Index -> (el as? JsonArray)?.getOrNull(p.n - 1)
    } }?.takeIf { it !is JsonNull }
    /** Reading finds a single name at any depth. Whatever changes a value that's already there has to find the same one. */
    private fun locate(root: JsonElement, path: List<Part>): List<Part> {
        val k = path.firstOrNull() as? Part.Key ?: return path
        if (at(root, path.take(1)) != null || path.drop(1).any { it is Part.Key }) return path
        fun deep(el: JsonElement): List<Part>? = when (el) {
            is JsonObject -> if (at(el, listOf(k)) != null) listOf(k) else el.entries.firstNotNullOfOrNull { (n, v) -> deep(v)?.let { listOf(Part.Key(n)) + it } }
            is JsonArray -> el.withIndex().firstNotNullOfOrNull { (i, v) -> deep(v)?.let { listOf(Part.Index(i + 1)) + it } }
            else -> null
        }
        return deep(root)?.let { it + path.drop(1) } ?: path
    }
    fun text(e: JsonElement) = if (e is JsonPrimitive) e.content else e.toString()

    /** The value at [path], or null when there's none. */
    fun read(json: String, path: List<Part>): String? = runCatching { root(json, NOT_JSON) }.getOrNull()?.let { r -> at(r, locate(r, path)) }?.let(::text)
    /** Changes a value that may already be there, wherever reading finds it. */
    fun change(json: String, path: List<Part>, value: JsonElement?): String = put(json, locate(root(json, NOT_JSON), path), value)
    /** Hands the list at [path] to [f] and puts back what it leaves. A list that isn't there yet starts out empty. */
    fun list(json: String, path: List<Part>, f: (MutableList<Item>) -> Unit): String {
        val r = root(json, NOT_JSON); val where = locate(r, path); val now = at(r, where)
        if (now != null && now !is JsonArray) throw StepFailure("There's no list at that place in the JSON, but ${if (now is JsonObject) "an object" else "a single value"}")
        val items = (now as? JsonArray).orEmpty().mapTo(ArrayList()) { Item(text(it), it) }; f(items)
        return put(json, where, JsonArray(items.map { it.json ?: element(it.text) }))
    }

    /** [json] with [value] put at [path], or taken out when [value] is null. Objects and lists on the way are made when they're missing. */
    fun put(json: String, path: List<Part>, value: JsonElement?): String {
        val root = root(json, "That variable doesn't hold JSON, so nothing can be put inside it")
        return (step(root, path, value) ?: JsonNull).toString()
    }

    private fun step(at: JsonElement, path: List<Part>, value: JsonElement?): JsonElement? {
        val p = path.firstOrNull() ?: return value
        val rest = path.drop(1)
        return when (p) {
            is Part.Key -> {
                // Reading counts from 0 when a number stands where a name would.
                if (at is JsonArray) p.name.toIntOrNull()?.let { return step(at, listOf(Part.Index(it + 1)) + rest, value) }
                if (at is JsonArray || at is JsonPrimitive && at !is JsonNull) throw StepFailure("\"${p.name}\" can't go there, because that part of the JSON isn't an object")
                val o = LinkedHashMap((at as? JsonObject).orEmpty()); if (value == null && p.name !in o) return JsonObject(o)
                step(o[p.name] ?: JsonNull, rest, value).let { if (it == null) o.remove(p.name) else o[p.name] = it }
                JsonObject(o)
            }
            is Part.Index -> {
                if (at is JsonObject || at is JsonPrimitive && at !is JsonNull) throw StepFailure("(${p.n}) can't go there, because that part of the JSON isn't a list")
                if (p.n !in 1..MAX_INDEX) throw StepFailure("Lists in JSON count from 1, so (${p.n}) isn't a place in one")
                val l = ArrayList((at as? JsonArray).orEmpty()); if (value == null && p.n > l.size) return JsonArray(l)
                while (l.size < p.n) l += JsonNull
                step(l[p.n - 1], rest, value).let { if (it == null) l.removeAt(p.n - 1) else l[p.n - 1] = it }
                JsonArray(l)
            }
        }
    }

    private val NUMBER = Regex("-?(?:0|[1-9]\\d*)(?:\\.\\d+)?(?:[eE][+-]?\\d+)?")
    /** 12 is a number, true is true, `{…}` and `[…]` are JSON, `"12"` in quotes is text, and so is everything else. */
    fun element(text: String): JsonElement {
        val t = text.trim()
        return when {
            t == "true" -> JsonPrimitive(true); t == "false" -> JsonPrimitive(false); t == "null" -> JsonNull
            NUMBER.matches(t) || t.startsWith("{") || t.startsWith("[") || t.length > 1 && t.startsWith("\"") && t.endsWith("\"") -> runCatching { Json.parseToJsonElement(t) }.getOrElse { JsonPrimitive(text) }
            else -> JsonPrimitive(text)
        }
    }
}
