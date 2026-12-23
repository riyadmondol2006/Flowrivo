package com.riyadm.flowrivo.core

/**
 * Glob-style matching: `*` is any run of characters, `+` is one or more, `/` separates alternatives,
 * and a leading `!` negates. Case is ignored unless the pattern itself contains a capital letter.
 * `~R` in front, or `!~R`, makes the rest a regex that may match anywhere.
 */
object Matching {
    fun matches(pattern: String, text: String): Boolean {
        if (pattern.isEmpty()) return text.isEmpty()
        if (pattern.startsWith("~R")) return Regex(pattern.drop(2)).containsMatchIn(text)
        if (pattern.startsWith("!") && pattern.length > 1) return !matches(pattern.drop(1), text)
        return splitAlternatives(pattern).any { matchesOne(it, text) }
    }

    /** An empty filter accepts everything; used for optional trigger fields. */
    fun accepts(filter: String, text: String?): Boolean =
        filter.isBlank() || matches(filter, text.orEmpty())

    private fun splitAlternatives(p: String): List<String> {
        val out = ArrayList<String>()
        val cur = StringBuilder()
        var i = 0
        while (i < p.length) {
            when {
                p[i] == '\\' && i + 1 < p.length -> { cur.append(p[i]).append(p[i + 1]); i++ }
                p[i] == '/' -> { out += cur.toString(); cur.clear() }
                else -> cur.append(p[i])
            }
            i++
        }
        out += cur.toString()
        // "/" on its own or a path such as "/sdcard" is a literal, not an alternation of blanks.
        return if (out.size > 1 && out.first().isEmpty()) listOf(p.replace("/", "\\/")) else out
    }

    private const val ANY = -1
    private const val RUN = -2

    /** Walks the text once, going back only to the latest `*`. A regex would try every split, which never ends on long text. */
    private fun matchesOne(p: String, text: String): Boolean {
        val want = ArrayList<Int>(p.length + 4)
        var i = 0
        while (i < p.length) {
            when (val c = p[i]) {
                '\\' -> if (i + 1 < p.length) want += p[++i].code else want += c.code
                '*' -> want += RUN
                '+' -> { want += ANY; want += RUN }
                else -> want += c.code
            }
            i++
        }
        val anyCase = p.none { it.isUpperCase() }
        var at = 0; var w = 0; var run = -1; var mark = 0
        while (at < text.length) {
            val x = if (w < want.size) want[w] else null
            when {
                x == ANY || x != null && x >= 0 && x.toChar().equals(text[at], anyCase) -> { at++; w++ }
                x == RUN -> { run = w++; mark = at }
                run >= 0 -> { w = run + 1; at = ++mark }
                else -> return false
            }
        }
        while (w < want.size && want[w] == RUN) w++
        return w == want.size
    }
}

object Conditions {
    fun eval(c: Cond?, expand: (String) -> String): Boolean = when (c) {
        null -> true
        is Cond.Test -> test(c, expand)
        is Cond.Group -> combine(c.mode, c.items.map { { eval(it, expand) } })
    }

    fun combine(mode: GroupMode, items: List<() -> Boolean>): Boolean = when {
        items.isEmpty() -> true
        mode == GroupMode.ALL -> items.all { it() }
        mode == GroupMode.ANY -> items.any { it() }
        mode == GroupMode.ONE -> items.count { it() } == 1
        else -> items.none { it() }
    }

    /** [combine] when some answers aren't known yet: null unless the rest already settle it. */
    fun combineKnown(mode: GroupMode, items: List<Boolean?>): Boolean? {
        val yes = items.count { it == true }; val unknown = items.any { it == null }
        return when {
            items.isEmpty() -> true
            mode == GroupMode.ALL -> if (items.any { it == false }) false else if (unknown) null else true
            mode == GroupMode.ANY -> if (yes > 0) true else if (unknown) null else false
            mode == GroupMode.ONE -> if (yes > 1) false else if (unknown) null else yes == 1
            else -> if (yes > 0) false else if (unknown) null else true
        }
    }

    private fun test(t: Cond.Test, expand: (String) -> String): Boolean {
        val l = expand(t.left)
        if (t.op == Op.SET) return isSet(t.left, l)
        if (t.op == Op.NOT_SET) return !isSet(t.left, l)
        val r = expand(t.right)
        return when (t.op) {
            Op.MATCHES -> Matching.matches(r, l)
            Op.NOT_MATCHES -> !Matching.matches(r, l)
            Op.EQ -> compare(l, r)?.let { it == 0 } ?: (l == r)
            Op.NEQ -> !(compare(l, r)?.let { it == 0 } ?: (l == r))
            Op.LT -> ordered(l, r) < 0
            Op.GT -> ordered(l, r) > 0
            Op.LTE -> ordered(l, r) <= 0
            Op.GTE -> ordered(l, r) >= 0
            Op.CONTAINS -> l.contains(r, ignoreCase = r.none { it.isUpperCase() })
            Op.REGEX -> Regex(r).containsMatchIn(l)
            Op.NOT_REGEX -> !Regex(r).containsMatchIn(l)
            Op.EVEN -> num(l)?.let { it % 2 == 0.0 } ?: false
            Op.ODD -> num(l)?.let { it % 2 != 0.0 } ?: false
            Op.SET, Op.NOT_SET -> error("handled above")
        }
    }

    /** An unset variable expands to its own name. */
    private fun isSet(raw: String, expanded: String) = expanded.isNotEmpty() && !(raw == expanded && raw.startsWith("%"))

    private fun num(s: String): Double? = s.trim().toDoubleOrNull() ?: Maths.evalOrNull(s)
    private fun compare(a: String, b: String): Int? {
        val x = a.trim().toDoubleOrNull(); val y = b.trim().toDoubleOrNull()
        // Next to a number, a variable that isn't set counts as 0, as it does in sums.
        if (x != null && y == null && Maths.isUnset(b)) return x.compareTo(0.0)
        if (y != null && x == null && Maths.isUnset(a)) return 0.0.compareTo(y)
        return if (x == null || y == null) null else x.compareTo(y)
    }
    private val DATE = Regex("\\d{4}-\\d{2}-\\d{2}\\b.*")
    private fun ordered(a: String, b: String): Int {
        // 2026-12-01 is a date, not a subtraction. Written this way, dates sort as text.
        if (DATE.matches(a.trim()) && DATE.matches(b.trim())) return a.trim().compareTo(b.trim())
        val x = num(a); val y = num(b)
        return if (x != null && y != null) x.compareTo(y) else a.compareTo(b, ignoreCase = true)
    }
}
