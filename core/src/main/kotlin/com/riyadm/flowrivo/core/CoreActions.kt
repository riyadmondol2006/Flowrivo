package com.riyadm.flowrivo.core

import kotlinx.coroutines.delay
import kotlinx.serialization.json.*
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.time.*
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeFormatterBuilder
import java.time.format.TextStyle
import java.time.temporal.ChronoField
import java.time.temporal.ChronoUnit
import java.time.temporal.IsoFields
import java.time.temporal.TemporalAccessor
import java.time.temporal.TemporalQueries
import java.util.Base64
import java.util.Locale
import kotlin.random.Random

/** Actions that need nothing from Android. */
object CoreActions {
    val all: List<ActionDef> get() = logic + variables

    private val noop: suspend StepScope.() -> Unit = {}

    private val logic = actions(Category.LOGIC) {
        action(Blocks.IF, "If", "Run the steps below only when something is true", 37, pure = true, keywords = "condition check when", run = noop)
        action(Blocks.ELSE, "Otherwise", "Run these steps when the If above wasn't true", 43, pure = true, keywords = "else elseif", run = noop)
        action(Blocks.END_IF, "End if", "Closes an If", 38, pure = true, run = noop)
        action(Blocks.FOR, "For each", "Repeat steps for every item in a list or range", 39, pure = true, keywords = "loop repeat iterate", form = {
            text("var", "Item variable", "item", true, legacy = 0, type = FieldType.VARIABLE)
            text("items", "Items", "1:10", true, "a,b,c or 1:10 or %list()", legacy = 1)
        }, run = noop)
        action(Blocks.END_FOR, "End for", "Closes a loop", 40, pure = true, run = noop)
        action(Blocks.BREAK, "Leave loop", "Stop looping and carry on after it", pure = true, keywords = "break exit", run = noop)
        action(Blocks.CONTINUE, "Next item", "Skip to the loop's next item", pure = true, keywords = "continue", run = noop)
        action(Blocks.GOTO, "Go to", "Jump to another step", 135, pure = true, keywords = "goto jump", form = {
            choice("to", "Go to", "number" to "Step number", "label" to "Labelled step", "loop_start" to "Loop's next item", "loop_end" to "End of loop", "if_end" to "End of If", default = "label", legacy = 0)
            number("number", "Step number", 1, 1, legacy = 1, showIf = "to" to setOf("number"))
            text("label", "Label", legacy = 2, showIf = "to" to setOf("label"))
        }, run = noop)
        action(Blocks.STOP, "Stop", "End this task, or another one", 137, pure = true, keywords = "end kill cancel", form = {
            switch("error", "Count as an error", legacy = 0)
            task("task", "Task to stop", required = false, legacy = 1)
            text("message", "Error message", showIf = "error" to setOf("true"))
        }, run = noop)
        action(Blocks.RETURN, "Return", "Hand a value back to whatever started this task", 126, pure = true, form = {
            long("value", "Value", legacy = 0)
            switch("stop", "End the task here", true, legacy = 1)
        }, run = noop)
        action("flow.anchor", "Section", "A heading that keeps long tasks readable, and a target for Go to", 300, 46, pure = true, keywords = "anchor label comment note group", run = noop)
        action("flow.wait", "Wait", "Pause before the next step", 30, pure = true, keywords = "delay sleep pause", form = {
            number("ms", "Milliseconds", 0, legacy = 0, advanced = true); number("s", "Seconds", 1, legacy = 1); number("m", "Minutes", 0, legacy = 2)
            number("h", "Hours", 0, legacy = 3, advanced = true); number("d", "Days", 0, legacy = 4, advanced = true)
        }) {
            val ms = numOr("ms") + numOr("s") * 1000 + numOr("m") * 60_000 + numOr("h") * 3_600_000 + numOr("d") * 86_400_000
            if (ms > 0) sleep(ms.toLong())
        }
        action("flow.wait_until", "Wait until", "Pause until something becomes true", 35, pure = true, keywords = "poll", form = {
            text("test", "Until", "", false, "For example %WIFI = on")
            number("ms", "Check every (milliseconds)", 0, legacy = 0, advanced = true); number("s", "Check every (seconds)", 1, legacy = 1)
            number("m", "Check every (minutes)", 0, legacy = 2, advanced = true); number("h", "Check every (hours)", 0, legacy = 3, advanced = true); number("d", "Check every (days)", 0, legacy = 4, advanced = true)
            number("timeout", "Give up after", 0, unit = "s", hint = "0 waits forever")
        }) {
            val every = (numOr("ms") + numOr("s") * 1000 + numOr("m") * 60_000 + numOr("h") * 3_600_000 + numOr("d") * 86_400_000).toLong().coerceAtLeast(100)
            val limit = numOr("timeout").toLong() * 1000
            val test = CondText.parse(raw("test")) ?: fail("Say what to wait for, for example %WIFI = on")
            var waited = 0L
            while (!Conditions.eval(test, ::expand)) {
                if (limit in 1..waited) fail("Still not true after ${limit / 1000} seconds")
                sleep(every); waited += every
            }
        }
        action("flow.run_task", "Run task", "Run another task and wait for it to finish", 130, pure = true, keywords = "perform call sub", form = {
            task("task", "Task", legacy = 0)
            long("par1", "First value (%par1)", legacy = 2); long("par2", "Second value (%par2)", legacy = 3)
            variable("result", "Save returned value in", legacy = 4)
            switch("pass", "Share this task's variables", legacy = 6, advanced = true)
            text("only", "Share only these", legacy = 7, advanced = true, hint = "name,other*", showIf = "pass" to setOf("true"))
            switch("clear", "Clear the result variable first", legacy = 8, advanced = true)
            switch("overwrite", "Let it change shared variables", legacy = 9, advanced = true, showIf = "pass" to setOf("true"))
            switch("background", "Don't wait for it")
        }) {
            val t = (host as? TaskLookup)?.workspace()?.findTask(req("task")) ?: fail("There's no task called \"${str("task")}\"")
            opt("result")?.let { if (bool("clear")) set(it, null) }
            val only = str("only")
            fun shared(m: Map<String, String>) = m.filterKeys { only.isBlank() || only.split(',').any { p -> Matching.matches(cleanName(p), it) } }
            val pass = if (bool("pass")) shared(vars.locals.snapshot()) else emptyMap()
            val inputs = buildMap { opt("par1")?.let { put("par1", it) }; opt("par2")?.let { put("par2", it) } }
            if (bool("background")) { (host as TaskLookup).launchTask(RunRequest(t, pass + inputs, "Started by ${run.task.name}", dryRun = run.request.dryRun)); return@action }
            val (trace, locals) = run.runner.runChild(run, RunRequest(t, inputs, "Started by ${run.task.name}"), pass)
            if (trace.status == RunStatus.FAILED) fail("${t.name} failed. ${trace.message}")
            if (bool("pass") && bool("overwrite")) shared(locals.snapshot()).filterKeys { it != "par1" && it != "par2" }.forEach { (k, v) -> set(k, v) }
            result("result", trace.result)
        }
    }

    private fun StepScope.numOr(key: String) = numOpt(key) ?: 0.0
    private suspend fun StepScope.sleep(ms: Long) = (host as? TaskLookup)?.sleep(ms) ?: delay(ms)

    /** The first 32 keep Tasker's order so imported actions line up. */
    private val CASE = listOf(
        "bytes_kb" to "Bytes to kilobytes", "bytes_mb" to "Bytes to megabytes", "bytes_gb" to "Bytes to gigabytes", "date_seconds" to "Date and time to seconds", "seconds_datetime" to "Seconds to date and time", "seconds_medium" to "Seconds to medium date and time", "seconds_long" to "Seconds to long date", "html_text" to "HTML to text", "c_f" to "Celsius to Fahrenheit", "f_c" to "Fahrenheit to Celsius", "cm_in" to "Centimetres to inches", "in_cm" to "Inches to centimetres", "m_ft" to "Metres to feet", "ft_m" to "Feet to metres", "kg_lb" to "Kilograms to pounds", "lb_kg" to "Pounds to kilograms", "km_mi" to "Kilometres to miles", "mi_km" to "Miles to kilometres", "url_decode" to "URL decode", "url_encode" to "URL encode", "bin_dec" to "Binary to decimal", "dec_bin" to "Decimal to binary", "hex_dec" to "Hex to decimal", "dec_hex" to "Decimal to hex", "b64_encode" to "Base64 encode", "b64_decode" to "Base64 decode", "md5" to "MD5", "sha1" to "SHA-1", "lower" to "lowercase", "upper" to "UPPERCASE", "sentence" to "Capitalise first letter", "json_encode" to "JSON encode", "capital" to "Capitalise words", "sha256" to "SHA-256", "trim" to "Trim spaces", "reverse" to "Reverse", "length" to "Length",
    )

    private fun whole(t: String, base: Int, kind: String) = t.trim().toLongOrNull(base)?.toString() ?: throw StepFailure("\"${t.take(40)}\" isn't a $kind number")
    /** Line breaks are fine. Anything else that isn't Base64 is a mistake worth hearing about, where Java's own reader would skip it. */
    fun base64(text: String): ByteArray = try { Base64.getDecoder().decode(text.filterNot { it.isWhitespace() }) } catch (e: IllegalArgumentException) { throw StepFailure("\"${text.trim().take(40)}\" isn't Base64") }
    fun regex(pattern: String, options: Set<RegexOption> = emptySet()): Regex = try { Regex(pattern, options) } catch (e: java.util.regex.PatternSyntaxException) { throw StepFailure("\"$pattern\" isn't a valid regex. ${e.description}") }

    fun convert(text: String, how: String): String {
        fun n() = text.trim().toDoubleOrNull() ?: throw StepFailure("\"${text.take(40)}\" isn't a number")
        fun hash(a: String) = MessageDigest.getInstance(a).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }
        fun f(v: Double) = Maths.format(v, 4)
        fun at() = Instant.ofEpochSecond(n().toLong()).atZone(ZoneId.systemDefault())
        return when (how) {
            "bytes_kb" -> f(n() / 1024); "bytes_mb" -> f(n() / 1048576); "bytes_gb" -> f(n() / 1073741824)
            "date_seconds" -> Dates.parse(text).epochSecond.toString()
            "seconds_datetime" -> at().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")); "seconds_medium" -> at().format(DateTimeFormatter.ofLocalizedDateTime(java.time.format.FormatStyle.MEDIUM))
            "seconds_long" -> at().format(DateTimeFormatter.ofLocalizedDate(java.time.format.FormatStyle.FULL))
            "html_text" -> org.jsoup.Jsoup.parse(text).text()
            "cm_in" -> f(n() / 2.54); "in_cm" -> f(n() * 2.54); "m_ft" -> f(n() / 0.3048); "ft_m" -> f(n() * 0.3048)
            "c_f" -> f(n() * 9 / 5 + 32); "f_c" -> f((n() - 32) * 5 / 9); "kg_lb" -> f(n() / 0.45359237); "lb_kg" -> f(n() * 0.45359237); "km_mi" -> f(n() / 1.609344); "mi_km" -> f(n() * 1.609344)
            "dec_bin" -> n().toLong().toString(2); "bin_dec" -> whole(text, 2, "binary"); "dec_hex" -> n().toLong().toString(16); "hex_dec" -> whole(text.trim().removePrefix("0x"), 16, "hex")
            "url_decode" -> try { URLDecoder.decode(text, "UTF-8") } catch (e: IllegalArgumentException) { throw StepFailure("\"${text.take(40)}\" isn't URL encoded. A % there needs two hex digits after it") }; "url_encode" -> URLEncoder.encode(text, "UTF-8").replace("+", "%20")
            "upper" -> text.uppercase(); "lower" -> text.lowercase()
            "capital" -> text.split(' ').joinToString(" ") { w -> w.replaceFirstChar { it.titlecase() } }; "sentence" -> text.replaceFirstChar { it.titlecase() }
            "json_encode" -> JsonPrimitive(text).toString(); "trim" -> text.trim(); "reverse" -> text.reversed(); "length" -> text.length.toString()
            "md5" -> hash("MD5"); "sha1" -> hash("SHA-1"); "sha256" -> hash("SHA-256")
            "b64_encode" -> Base64.getEncoder().encodeToString(text.toByteArray()); "b64_decode" -> String(base64(text))
            else -> throw StepFailure("Unknown conversion \"$how\"")
        }
    }

    private val variables = actions(Category.VARIABLES) {
        action("var.set", "Set variable", "Store text or the answer to a sum", 547, pure = true, keywords = "assign calculate maths", form = {
            variable("name", "Variable", required = true, legacy = 0); long("to", "Value", legacy = 1)
            switch("deep", "Also expand variables inside variables", legacy = 2, advanced = true); switch("maths", "Do the maths", legacy = 3); switch("append", "Add to the end", legacy = 4)
            slider("digits", "Decimal places", 3, 0, 10, legacy = 5, advanced = true)
        }) {
            val text = if (bool("deep")) expandDeep(raw("to")) else str("to")
            val v = if (bool("maths")) Maths.format(Maths.eval(text), int("digits", 3)) else text
            if (bool("append")) change(req("name"), valueOf(str("name")).orEmpty() + v) else set(req("name"), v)
        }
        action("var.set_many", "Set several variables", "Fill many variables in one step", 389, pure = true, keywords = "multiple", form = {
            long("names", "Names", required = true, hint = "One per line, or name=value lines", legacy = 1); text("split", "Names separated by", "", legacy = 2, advanced = true)
            long("values", "Values", legacy = 3); text("vsplit", "Values separated by", "", legacy = 4, advanced = true)
            switch("maths", "Do the maths", legacy = 5, advanced = true); slider("digits", "Decimal places", 3, 0, 10, legacy = 6, advanced = true); switch("keep", "Keep values that already exist", legacy = 7, advanced = true)
        }) {
            fun parts(t: String, s: String) = if (s.isEmpty()) (if ('\n' in t) t.lines() else t.split(',')) else t.split(s)
            val names = parts(raw("names"), str("split")).filter { it.isNotBlank() }
            val vals = raw("values").ifEmpty { null }?.let { parts(it, str("vsplit")) }
            names.forEachIndexed { i, n ->
                val eq = str("vsplit").takeIf { it.isNotBlank() && !VAR_NAME.matches(it) } ?: "="; val (name, inline) = if (vals == null && eq in n) n.substringBefore(eq) to n.substringAfter(eq) else n to vals?.getOrNull(i)
                val key = cleanName(expand(name))
                if (bool("keep") && valueOf(key) != null) return@forEachIndexed
                val v = expand(inline.orEmpty())
                set(key, if (bool("maths")) Maths.evalOrNull(v)?.let { Maths.format(it, int("digits", 3)) } ?: v else v)
            }
        }
        action("var.clear", "Clear variable", "Forget a variable's value", 549, pure = true, keywords = "unset delete", form = {
            variable("name", "Variable", required = false, legacy = 0); switch("pattern", "Name is a pattern", legacy = 1, advanced = true); switch("locals", "Only this task's variables", legacy = 2, advanced = true); switch("all", "Clear every variable", legacy = 3, advanced = true)
        }) {
            // A key in square brackets may hold a slash or a comma of its own.
            val names = str("name").split(Regex("[/,](?![^\\[]*\\])")).map { n -> cleanName(n.trim()).let { p -> p.removeSuffix("()").takeIf { JsonEdit.split(it) != null } ?: p } }.filter { it.isNotEmpty() }
            if (names.isEmpty() && !bool("all")) fail("Choose a variable")
            val all = (if (bool("locals")) vars.locals.names() else vars.names()).toList()
            val hit = if (bool("all")) all else if (bool("pattern")) all.filter { n -> names.any { Matching.matches(it, n.removeSuffix("()")) } } else names.flatMap { listOf(it, "$it()") }.filter { it in all || !it.endsWith("()") }
            hit.forEach { if (it.endsWith("()")) setList(it.dropLast(2), null) else if (JsonEdit.split(it) != null) { if (!bool("locals") || !isGlobalName(it.takeWhile { c -> c.isLetterOrDigit() || c == '_' })) change(it, null) } else set(it, null) }
        }
        action("var.add", "Add to variable", "Count up", 888, pure = true, keywords = "increment plus", form = {
            variable("name", "Variable", required = true, legacy = 0); number("by", "Add", 1, legacy = 1); number("wrap", "Start again after", 0, legacy = 2, advanced = true, hint = "0 never wraps")
        }) { bump(1) }
        action("var.subtract", "Subtract from variable", "Count down", 890, pure = true, keywords = "decrement minus", form = {
            variable("name", "Variable", required = true, legacy = 0); number("by", "Subtract", 1, legacy = 1); number("wrap", "Start again after", 0, legacy = 2, advanced = true, hint = "0 never wraps")
        }) { bump(-1) }
        action("var.random", "Random number", "Pick a number between two others", 545, pure = true, keywords = "randomize dice", form = {
            variable("name", "Save in", "random", true, legacy = 0); number("min", "Lowest", 1, Int.MIN_VALUE, legacy = 1); number("max", "Highest", 100, Int.MIN_VALUE, legacy = 2)
        }) {
            val a = int("min"); val b = int("max"); if (b < a) fail("Highest is below lowest")
            set(req("name"), Random.nextLong(a.toLong(), b.toLong() + 1))
        }
        action("var.split", "Split text", "Break text into a list", 590, pure = true, form = {
            variable("name", "Variable", required = true, legacy = 0); text("by", "Split at", ",", legacy = 1); switch("delete", "Clear the original", legacy = 2, advanced = true); switch("regex", "Split at a regex", legacy = 3, advanced = true)
        }) {
            val n = cleanName(req("name")); val v = valueOf(n) ?: fail("%$n isn't set"); val by = str("by")
            val out = when { bool("regex") -> v.split(regex(by)); by.isEmpty() -> v.map { it.toString() }; else -> v.split(expandNewline(by)) }
            if (bool("delete") && VAR_NAME.matches(n)) set(n, null)
            setList(n, out)
        }
        action("var.join", "Join list", "Glue a list into one piece of text", 592, pure = true, form = {
            variable("name", "List", required = true, legacy = 0); text("by", "Put between items", ",", legacy = 1); switch("delete", "Clear the list", legacy = 2, advanced = true)
        }) {
            val n = cleanName(req("name")).removeSuffix("()"); val a = itemsOf(n)
            if (bool("delete") && VAR_NAME.matches(n)) setList(n, null)
            set(n, a.joinToString(expandNewline(str("by"))))
        }
        action("var.section", "Part of text", "Keep only some of the characters", 597, pure = true, keywords = "substring section", form = {
            variable("name", "Variable", required = true, legacy = 0); number("from", "Start at character", 1, legacy = 1); number("length", "How many", 1, legacy = 2); switch("fit", "Shorten if the text ends early", legacy = 3, advanced = true); variable(legacy = 4)
        }) {
            val n = cleanName(req("name")); val v = valueOf(n) ?: fail("%$n isn't set"); val from = int("from") - 1; val len = int("length")
            if (from !in 0..v.length || (from + len > v.length && !bool("fit"))) fail("The text has only ${v.length} characters")
            set(opt("var") ?: n, v.substring(from, (from + len).coerceAtMost(v.length)))
        }
        action("var.replace", "Find and replace", "Search text, and swap what matches", 598, pure = true, keywords = "search regex", form = {
            variable("name", "Variable", required = true, legacy = 0); text("find", "Find (regex)", required = true, legacy = 1); switch("nocase", "Ignore case", legacy = 2); switch("multiline", "^ and $ match each line", legacy = 3, advanced = true)
            switch("once", "First match only", legacy = 4, advanced = true); variable("matches", "Save matches in list", legacy = 5); switch("replace", "Replace matches", true, legacy = 6); text("with", "Replace with", legacy = 7, showIf = "replace" to setOf("true"))
        }) {
            val n = cleanName(req("name")); val v = valueOf(n) ?: fail("%$n isn't set")
            val rx = regex(req("find"), buildSet { if (bool("nocase")) add(RegexOption.IGNORE_CASE); if (bool("multiline")) add(RegexOption.MULTILINE) })
            val found = rx.findAll(v).map { it.value }.toList().let { if (bool("once")) it.take(1) else it }
            resultList("matches", found)
            if (bool("replace")) set(n, expandNewline(str("with")).let { w -> try { if (bool("once")) rx.replaceFirst(v, w) else rx.replace(v, w) } catch (e: RuntimeException) { fail("The replacement names a group that Find doesn't have. Type \\$ for a plain dollar sign") } })
            log("${found.size} matches")
        }
        action("var.match", "Match pattern", "Pull pieces out of text with a pattern or regex", 396, pure = true, keywords = "extract regex", form = {
            choice("type", "Using", "simple" to "Simple pattern", "regex" to "Regex", legacy = 1); long("text", "Text", required = true, legacy = 2)
            text("regex", "Regex", hint = "(?<name>\\w+)", legacy = 3, showIf = "type" to setOf("regex")); text("pattern", "Pattern", hint = "Hello \$name, you are \$age", legacy = 4, showIf = "type" to setOf("simple"))
            out("mt_match_found", "true when something matched"); out("mt_match", "Whole matches", true); out("mt_group", "Captured groups", true)
        }) {
            val rx = if (choice("type") == "regex") regex(req("regex")) else simplePattern(req("pattern"))
            val text = str("text"); val all = rx.findAll(text).toList()
            set("mt_match_found", all.isNotEmpty()); setList("mt_match", all.map { it.value }); setList("mt_group", all.flatMap { it.groupValues.drop(1) })
            Regex("\\(\\?<([A-Za-z][A-Za-z0-9]*)>").findAll(rx.pattern).map { it.groupValues[1] }.forEach { g -> all.mapNotNull { it.groups[g]?.value }.let { l -> set(g, l.firstOrNull()); if (l.size > 1) setList(g, l) } }
            log(if (all.isEmpty()) "No match" else "${all.size} matches")
        }
        action("var.convert", "Convert", "Change units, case, encodings and more", 596, pure = true, keywords = "upper lower base64 hash url hex", form = {
            variable("name", "Variable", required = true, legacy = 0); choice("how", "Convert", *CASE.toTypedArray(), default = "upper", legacy = 1); variable(legacy = 2); switch("urlsafe", "Base64 for web addresses", legacy = 3, advanced = true)
        }) {
            val n = cleanName(req("name")); val how = choice("how"); val t = valueOf(n) ?: fail("%$n isn't set"); val web = bool("urlsafe") && how.startsWith("b64")
            set(opt("var") ?: n, if (web && how == "b64_decode") convert(t.replace('-', '+').replace('_', '/'), how) else convert(t, how).let { if (web) it.replace('+', '-').replace('/', '_') else it })
        }
        action("var.map", "Scale number", "Map a number from one range to another", 399, pure = true, keywords = "range map", form = {
            text("in", "Number", required = true, legacy = 1); text("a", "From lowest", "0", legacy = 2); text("b", "From highest", "100", legacy = 3); text("c", "To lowest", "0", legacy = 4); text("d", "To highest", "255", legacy = 5)
            switch("invert", "Flip direction", legacy = 6, advanced = true); switch("clamp", "Keep inside the range", true, legacy = 7); slider("digits", "Decimal places", 3, 0, 10, legacy = 8, advanced = true); variable("var", "Save in", "mapped", legacy = 9)
        }) {
            val a = num("a"); val b = num("b"); val c = num("c"); val d = num("d"); if (a == b) fail("The first range is empty")
            var t = (num("in") - a) / (b - a); if (bool("invert")) t = 1 - t; if (bool("clamp")) t = t.coerceIn(0.0, 1.0)
            set(opt("var") ?: "mapped", Maths.format(c + t * (d - c), int("digits", 3)))
        }
        action("list.set", "Set list", "Fill a list", 354, pure = true, keywords = "array", form = {
            variable("name", "List", required = true, legacy = 0); long("values", "Items", required = true, legacy = 1); text("split", "Separated by", "", hint = "Comma or new line if empty", legacy = 2, advanced = true)
        }) { val v = str("values"); val s = expandNewline(str("split")); setList(cleanName(req("name")), if (v.trimStart().startsWith("[") && s.isEmpty()) Structured.json(v, "()") ?: listOf(v) else if (s.isEmpty()) (if ('\n' in v) v.lines() else v.split(',')) else v.split(s)) }
        action("list.push", "Add to list", "Insert an item", 355, pure = true, keywords = "array push insert", form = {
            variable("name", "List", required = true, legacy = 0); number("at", "At position", null, legacy = 1, hint = "Empty adds to the end"); long("value", "Item", legacy = 2); switch("fill", "Fill gaps with blanks", legacy = 3, advanced = true)
        }) {
            editList(req("name")) { l ->
                val at = intOpt("at")?.coerceAtLeast(1) ?: (l.size + 1)
                if (bool("fill")) while (l.size < at - 1) l.add(Item(""))
                l.add((at - 1).coerceAtMost(l.size), Item(str("value")))
            }
        }
        action("list.pop", "Take from list", "Remove an item and keep it", 356, pure = true, keywords = "array pop remove", form = {
            variable("name", "List", required = true, legacy = 0); number("at", "Position", 1, legacy = 1); variable("to", "Save item in", legacy = 2)
        }) { var v = ""; editList(req("name")) { l -> val i = int("at") - 1; if (i !in l.indices) fail("The list has ${l.size} ${if (l.size == 1) "item" else "items"}, so there's no number ${i + 1}"); v = l.removeAt(i).text }; result("to", v) }
        action("list.clear", "Clear list", "Empty a list", 357, pure = true, keywords = "array", form = { variable("name", "List", required = true, legacy = 0) }) { val n = cleanName(req("name")).removeSuffix("()"); if (JsonEdit.split(n) == null) setList(n, null) else editList(n) { it.clear() } }
        action("list.process", "Sort or tidy list", "Sort, shuffle, reverse or remove duplicates", 369, pure = true, keywords = "array sort shuffle unique", form = {
            variable("name", "List", required = true, legacy = 0)
            choice("how", "Do", "reverse" to "Reverse", "sort_case" to "Sort, capitals first", "sort" to "Sort A to Z", "sort_len" to "Sort shortest first", "sort_long" to "Sort longest first", "sort_num_int" to "Sort by whole number", "sort_num" to "Sort by number", "shuffle" to "Shuffle", "squash" to "Remove blanks", "unique" to "Remove duplicates", "left" to "Move the first item to the end", "right" to "Move the last item to the front", default = "sort", legacy = 1)
        }) {
            editList(req("name")) { m -> val l = m.toList(); val new = when (choice("how")) {
                "reverse" -> l.reversed(); "sort_case" -> l.sortedBy { it.text }; "sort_len" -> l.sortedBy { it.text.length }; "sort_long" -> l.sortedByDescending { it.text.length }; "sort_num", "sort_num_int" -> l.sortedBy { it.text.trim().toDoubleOrNull() ?: Double.MAX_VALUE }
                "shuffle" -> l.shuffled(); "squash" -> l.filter { it.text.isNotEmpty() }; "unique" -> l.distinctBy { it.text }; "left" -> if (l.isEmpty()) l else l.drop(1) + l[0]; "right" -> if (l.isEmpty()) l else listOf(l.last()) + l.dropLast(1); else -> l.sortedWith(compareBy(String.CASE_INSENSITIVE_ORDER) { it.text })
            }; m.clear(); m += new }
        }
        action("list.merge", "Combine lists", "Line several lists up side by side", 393, pure = true, keywords = "array zip merge", form = {
            text("names", "Lists", required = true, hint = "names,ages", legacy = 1); choice("type", "Combine", "simple" to "With a separator", "format" to "With a template", legacy = 2); text("by", "Separator", " ", legacy = 3, showIf = "type" to setOf("simple"))
            long("format", "Template", hint = "%names is %ages", legacy = 4, showIf = "type" to setOf("format")); variable("var", "Save in list", "merged", legacy = 5); variable("joined", "Also save as text in", advanced = true); text("joiner", "Text separator", "\\n", legacy = 6, advanced = true); switch("expand", "Fill in variables inside the items", advanced = true)
        }) {
            val names = str("names").split(',', '\n').map { cleanName(it).removeSuffix("()") }.filter { it.isNotEmpty() }; val cols = names.map { n -> itemsOf(n).map { if (bool("expand")) expand(it) else it } }
            val rows = (0 until (cols.maxOfOrNull { it.size } ?: 0)).map { i ->
                if (choice("type") == "simple") cols.joinToString(expandNewline(str("by"))) { it.getOrElse(i) { "" } }
                else Expander(MemoryVarStore(names.mapIndexed { c, n -> n to cols[c].getOrElse(i) { "" } }.toMap())).expand(raw("format"))
            }
            setList(opt("var") ?: "merged", rows); result("joined", rows.joinToString(expandNewline(str("joiner"))))
        }
        action("list.compare", "Compare lists", "Find what's shared and what's different", 448, pure = true, keywords = "array difference", form = {
            text("names", "Two lists", required = true, hint = "old,new", legacy = 1); out("ac_both", "In both", true); out("ac_first", "Only in the first", true); out("ac_second", "Only in the second", true); out("ac_same", "true when identical")
        }) {
            val (a, b) = str("names").split(',', '\n').filter { it.isNotBlank() }.map { itemsOf(it) }.also { if (it.size != 2) fail("Name exactly two lists") }
            setList("ac_both", a.filter { it in b }.distinct()); setList("ac_first", a.filter { it !in b }.distinct()); setList("ac_second", b.filter { it !in a }.distinct()); set("ac_same", a == b)
        }
        action("list.vars", "List variables", "Get the names of every variable that's set", pure = true, form = { variable("name", "Save in list", "names", true); text("match", "Only names matching", "") }) {
            setList(req("name"), vars.names().filter { Matching.accepts(str("match"), it.removeSuffix("()")) }.map { "%$it" }.sorted())
        }
        action("var.test", "Inspect text", "Length, word count, type and more", 345, pure = true, form = {
            choice("type", "Get", "length" to "Length", "words" to "Word count", "lines" to "Line count", "number" to "Is it a number?", "json" to "Is it valid JSON?", "structure" to "Structure type"); long("data", "Text", required = true, legacy = 1); variable("var", required = true, default = "result", legacy = 2)
        }) {
            val d = str("data")
            result("var", when (choice("type")) { "words" -> d.split(Regex("\\s+")).count { it.isNotEmpty() }; "lines" -> d.lines().size; "number" -> d.trim().toDoubleOrNull() != null; "json" -> runCatching { Json.parseToJsonElement(d) }.isSuccess
                "structure" -> structureOf(d); else -> d.length })
        }
        action("var.structure", "Set structure type", "Say whether a variable holds JSON, HTML, XML or CSV", 392, pure = true, form = {
            variable("name", "Variable", required = true, legacy = 1); choice("type", "Treat as", "auto" to "Detect", "json" to "JSON", "html" to "HTML or XML", "csv" to "CSV", "text" to "Plain text"); out("structure", "What it looks like")
        }) { val v = valueOf(req("name")) ?: fail("%${str("name")} isn't set"); val s = structureOf(v); set("structure", s); val want = choice("type"); if (want != "auto" && want != "text" && want != s && !(want == "html" && s == "xml")) fail("That text looks like $s, not $want") }
        action("json.format", "Format JSON", "Tidy or shrink JSON", 488, pure = true, keywords = "pretty minify", form = {
            long("json", "JSON", required = true, legacy = 1); choice("format", "Format", "pretty" to "Readable", "mini" to "Compact"); slider("indent", "Indent", 2, 1, 8, advanced = true); variable("var", "Save in", "json")
        }) {
            val el = try { Json.parseToJsonElement(str("json")) } catch (e: Exception) { fail("That isn't valid JSON: ${e.message?.lineSequence()?.firstOrNull()}") }
            @OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
            set(opt("var") ?: "json", if (choice("format") == "mini") el.toString() else Json { prettyPrint = true; prettyPrintIndent = " ".repeat(int("indent", 2)) }.encodeToString(JsonElement.serializer(), el))
        }
        action("json.read", "Read from JSON, HTML or CSV", "Pull values out with a path or CSS query", pure = true, keywords = "parse xml scrape select", form = {
            long("data", "Data", required = true); text("path", "Path or query", required = true, hint = "user.name, div.price or Email"); text("attr", "HTML attribute", advanced = true, hint = "href"); variable("var", "Save in", "value", true); switch("list", "Save every match as a list")
        }) { val r = Structured.all(str("data"), str("path"), opt("attr")).orEmpty(); if (r.isEmpty()) log("Nothing matched"); if (bool("list")) setList(str("var"), r) else set(str("var"), r.firstOrNull()) }
        action("date.format", "Date and time", "Read, change and format dates", 394, pure = true, keywords = "clock parse timestamp offset", form = {
            choice("from", "Start from", "format" to "Text in a set format", "now" to "Now", "millis" to "Milliseconds since 1970", "seconds" to "Seconds since 1970", "auto" to "Text, any common format", default = "now", legacy = 1)
            text("in", "Date", legacy = 2, showIf = "from" to setOf("auto", "seconds", "millis", "format")); text("infmt", "Input format", "yyyy-MM-dd HH:mm", legacy = 3, showIf = "from" to setOf("format"))
            text("out", "Show as", "yyyy-MM-dd HH:mm", legacy = 5, hint = "EEE d MMM, HH:mm"); text("offset", "Shift by", "0", legacy = 11); choice("unit", "Unit", "none" to "Don't shift", "seconds" to "Seconds", "minutes" to "Minutes", "hours" to "Hours", "days" to "Days", "weeks" to "Weeks", "months" to "Months", "years" to "Years", legacy = 10)
            text("zone", "Time zone", advanced = true, legacy = 12, hint = "Europe/Paris"); variable("var", "Save in", "date")
            out("dt_seconds", "Seconds since 1970"); out("dt_millis", "Milliseconds since 1970"); out("dt_year", "Year"); out("dt_month", "Month number"); out("dt_day", "Day of month"); out("dt_hour", "Hour"); out("dt_minute", "Minute"); out("dt_second", "Second"); out("dt_weekday", "Day name"); out("dt_month_name", "Month name"); out("dt_week", "Week of year"); out("dt_day_of_year", "Day of year"); out("dt_leap", "Leap year")
        }) {
            val zone = opt("zone")?.let { runCatching { ZoneId.of(it) }.getOrElse { fail("I don't know the time zone \"${str("zone")}\"") } } ?: ZoneId.systemDefault()
            val at = when (choice("from")) { "now" -> Instant.now(); "seconds" -> Instant.ofEpochSecond(num("in").toLong()); "millis" -> Instant.ofEpochMilli(num("in").toLong()); "format" -> Dates.parse(req("in"), str("infmt"), zone); else -> Dates.parse(req("in"), null, zone) }
            var z = at.atZone(zone); val n = (numOpt("offset") ?: 0.0).toLong()
            z = when (choice("unit")) { "seconds" -> z.plusSeconds(n); "minutes" -> z.plusMinutes(n); "hours" -> z.plusHours(n); "days" -> z.plusDays(n); "weeks" -> z.plusWeeks(n); "months" -> z.plusMonths(n); "years" -> z.plusYears(n); else -> z }
            set(opt("var") ?: "date", try { z.format(DateTimeFormatter.ofPattern(str("out").ifBlank { "yyyy-MM-dd HH:mm" }, Locale.getDefault())) } catch (e: RuntimeException) { fail("\"${str("out")}\" isn't a date format. Use letters such as yyyy-MM-dd HH:mm, and put words in 'quotes'") })
            set("dt_seconds", z.toEpochSecond()); set("dt_millis", z.toInstant().toEpochMilli()); set("dt_year", z.year); set("dt_month", z.monthValue); set("dt_day", z.dayOfMonth); set("dt_hour", z.hour); set("dt_minute", z.minute); set("dt_second", z.second)
            set("dt_weekday", z.dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault())); set("dt_month_name", z.month.getDisplayName(TextStyle.FULL, Locale.getDefault())); set("dt_week", z.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR)); set("dt_day_of_year", z.dayOfYear); set("dt_leap", Year.isLeap(z.year.toLong()))
        }
    }

    private fun StepScope.bump(sign: Int) {
        val n = cleanName(req("name")); val cur = valueOf(n)?.toDoubleOrNull() ?: 0.0
        var v = cur + sign * num("by"); val wrap = numOpt("wrap") ?: 0.0
        if (wrap > 0) { if (v > wrap) v = 0.0 else if (v < 0) v = wrap }
        change(n, Maths.format(v, 10))
    }

    fun expandNewline(s: String) = s.replace("\\n", "\n").replace("\\t", "\t")

    fun structureOf(s: String): String {
        val t = s.trim()
        return when {
            (t.startsWith("{") || t.startsWith("[")) && runCatching { Json.parseToJsonElement(t) }.isSuccess -> "json"
            t.startsWith("<") -> if (Regex("<!doctype html|<html|<body|<div", RegexOption.IGNORE_CASE).containsMatchIn(t.take(2000))) "html" else "xml"
            t.lines().size > 1 && t.lineSequence().first().contains(',') -> "csv"
            else -> "text"
        }
    }

    /** `Hello $name, you are #age` becomes a regex with named groups. `$` takes any text and `#` takes digits. */
    fun simplePattern(p: String): Regex {
        val rx = StringBuilder(); var i = 0
        while (i < p.length) {
            val m = if (p[i] == '$' || p[i] == '#') Regex("[$#]([A-Za-z][A-Za-z0-9]*)?").matchAt(p, i) else null
            if (m != null) { val any = if (p[i] == '#') "\\d+" else ".+?"; rx.append(if (m.groupValues[1].isEmpty()) "(?:$any)" else "(?<${m.groupValues[1]}>$any)"); i += m.value.length } else { rx.append(Regex.escape(p[i].toString())); i++ }
        }
        return Regex("^$rx$", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.MULTILINE, RegexOption.IGNORE_CASE))
    }
}

/** Host services that core actions need. */
interface TaskLookup {
    fun workspace(): Workspace
    fun launchTask(request: RunRequest)
    /** Waits in real time. A plain delay stops counting while the phone sleeps. */
    suspend fun sleep(ms: Long) = delay(ms)
}

object Dates {
    private val COMMON = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd'T'HH:mm:ss", "yyyy-MM-dd'T'HH:mm", "yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm", "yyyy-MM-dd HH.mm", "yyyy-MM-dd", "dd/MM/yyyy HH:mm", "dd/MM/yyyy", "dd.MM.yyyy HH:mm", "dd.MM.yyyy", "d MMM yyyy HH:mm", "d MMM yyyy", "MMM d, yyyy", "yyyyMMdd", "HH:mm:ss", "HH:mm", "HH.mm", "h:mm a")

    fun parse(text: String, format: String? = null, zone: ZoneId = ZoneId.systemDefault()): Instant {
        val t = text.trim(); if (format != null && runCatching { DateTimeFormatter.ofPattern(format) }.isFailure) throw StepFailure("\"$format\" isn't a date format. Use letters such as yyyy-MM-dd HH:mm")
        if (format == null) {
            t.toLongOrNull()?.let { if (t.length in 9..13 && t.length != 8) return if (it > 100_000_000_000) Instant.ofEpochMilli(it) else Instant.ofEpochSecond(it) }
            runCatching { return Instant.parse(t) }
        }
        for (f in format?.let(::listOf) ?: COMMON) {
            val p = runCatching { DateTimeFormatterBuilder().parseCaseInsensitive().appendPattern(f).toFormatter(Locale.getDefault()).parse(t) }.getOrNull() ?: continue
            return resolve(p, zone)
        }
        throw StepFailure(if (format == null) "I can't read \"$t\" as a date" else "\"$t\" doesn't fit the format $format")
    }

    private fun resolve(p: TemporalAccessor, zone: ZoneId): Instant {
        if (p.isSupported(ChronoField.INSTANT_SECONDS)) return Instant.from(p)
        val z = p.query(TemporalQueries.zone()) ?: zone
        val date = p.query(TemporalQueries.localDate()) ?: LocalDate.now(z)
        return ZonedDateTime.of(date, p.query(TemporalQueries.localTime()) ?: LocalTime.MIDNIGHT, z).toInstant()
    }

    /** Next time [at] comes round on one of [days] (1 = Monday), after [from]. */
    fun next(at: LocalTime, days: Set<Int>, from: ZonedDateTime): ZonedDateTime {
        for (d in 0L..7L) {
            val day = from.toLocalDate().plusDays(d)
            if (days.isNotEmpty() && day.dayOfWeek.value !in days) continue
            val z = day.atTime(at).atZone(from.zone)
            if (z.isAfter(from)) return z
        }
        return from.plus(7, ChronoUnit.DAYS)
    }
}

/** Reads short conditions such as `%WIFI = on` or `%BATT < 20 and %x is set`. */
object CondText {
    private val OPS = listOf("!~R" to Op.NOT_REGEX, "~R" to Op.REGEX, "!~" to Op.NOT_MATCHES, "~" to Op.MATCHES, "!=" to Op.NEQ, "≠" to Op.NEQ, "<=" to Op.LTE, "≤" to Op.LTE, ">=" to Op.GTE, "≥" to Op.GTE, "==" to Op.EQ, "=" to Op.EQ, "<" to Op.LT, ">" to Op.GT)
    fun parse(text: String): Cond? {
        if (text.isBlank()) return null
        if (text.startsWith("{\"")) runCatching { return FlowrivoJson.decodeFromString(Cond.serializer(), text) }
        val ors = text.split(Regex("\\s+or\\s+", RegexOption.IGNORE_CASE))
        if (ors.size > 1) return Cond.Group(GroupMode.ANY, ors.mapNotNull(::parse))
        val ands = text.split(Regex("\\s+and\\s+", RegexOption.IGNORE_CASE))
        if (ands.size > 1) return Cond.Group(GroupMode.ALL, ands.mapNotNull(::parse))
        val t = text.trim()
        Regex("(.+?)\\s+(?:(isn't set|is not set|not set|unset)|((?:is )?set)|(is even)|(is odd))", RegexOption.IGNORE_CASE).matchEntire(t)?.let { m -> val g = m.groupValues; return Cond.Test(g[1], when { g[2].isNotEmpty() -> Op.NOT_SET; g[3].isNotEmpty() -> Op.SET; g[4].isNotEmpty() -> Op.EVEN; else -> Op.ODD }) }
        val hit = OPS.mapNotNull { (s, op) -> t.indexOf(s).takeIf { it > 0 }?.let { Triple(it, s, op) } }.minWithOrNull(compareBy({ it.first }, { -it.second.length })) ?: return Cond.Test(t, Op.SET)
        return Cond.Test(t.substring(0, hit.first).trim(), hit.third, t.substring(hit.first + hit.second.length).trim())
    }
    /** Text that [parse] reads back exactly. Nested groups have no short form, so they're written as JSON. */
    fun write(c: Cond): String = show(c).let { if (runCatching { parse(it) }.getOrNull() == c) it else Json(FlowrivoJson) { prettyPrint = false }.encodeToString(Cond.serializer(), c) }
    fun show(c: Cond?): String = when (c) {
        null -> ""
        is Cond.Test -> if (c.op.unary) "${c.left} ${c.op.label}" else "${c.left} ${c.op.symbol} ${c.right}"
        is Cond.Group -> c.items.joinToString(when (c.mode) { GroupMode.ANY -> " or "; GroupMode.ONE -> " xor "; else -> " and " }) { if (it is Cond.Group) "(${show(it)})" else show(it) }.let { if (c.mode == GroupMode.NONE) "not ($it)" else it }
    }
}
