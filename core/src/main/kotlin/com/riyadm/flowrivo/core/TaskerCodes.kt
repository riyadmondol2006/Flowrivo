package com.riyadm.flowrivo.core

/**
 * One old action, event or state being turned into ours. Rules read arguments by position and fill fields by key.
 * Every position read and every option chosen is remembered, so tests can check them against the original's own list.
 */
class OldItem(val code: Int, private val raw: Map<Int, String>, val rows: List<Pair<String, String>> = emptyList(), private val used: Set<String> = emptySet()) {
    var type = ""; private set
    /** Values already in our own words. */
    val args = LinkedHashMap<String, String>()
    /** Field key to old position, converted by the field's type. */
    val copies = LinkedHashMap<String, Int>()
    val read = sortedSetOf<Int>()
    val before = ArrayList<Pair<String, Map<String, String>>>()
    val after = ArrayList<Pair<String, Map<String, String>>>()
    val notes = ArrayList<String>()
    var enabled = true; private set

    fun to(id: String) { type = id }
    fun s(i: Int): String { read += i; return raw[i].orEmpty() }
    fun n(i: Int): Int? = s(i).trim().toDoubleOrNull()?.toInt()
    fun on(i: Int): Boolean = truthy(s(i))
    fun isVar(i: Int) = '%' in s(i)
    /** True when the file reads this built-in variable somewhere. */
    fun uses(name: String) = name in used
    fun set(key: String, value: Any?) { value?.toString()?.let { args[key] = it } }
    fun copy(vararg pairs: Pair<String, Int>) = pairs.forEach { (k, i) -> read += i; copies[k] = i }
    /** An option chosen by position. A variable stays as it is, because its value isn't known yet. */
    fun pick(key: String, i: Int, vararg ids: String) { val v = s(i); if ('%' in v) args[key] = v else ids.getOrNull(v.trim().toIntOrNull() ?: 0)?.takeIf { it.isNotEmpty() }?.let { args[key] = it } }
    fun note(text: String) { notes += text }
    /** Keeps the step but switches it off, because running it would do something else than before. */
    fun off(why: String) { enabled = false; note(why) }
}

/**
 * How old codes translate when positions alone don't do it: several codes share one of our actions, options are ordered
 * differently, or a value has another meaning. Codes that aren't here use the `legacy` positions on the fields.
 */
object TaskerCodes {
    private fun lines(s: String) = s.split('\n').map { it.trim() }.filter { it.isNotEmpty() }
    private fun list(s: String) = s.split(',', '\n').map { it.trim() }.filter { it.isNotEmpty() }
    /** `name:value` lines become the `name=value` lines our forms use. */
    private fun pairs(s: String) = lines(s).joinToString("\n") { l -> val c = l.indexOf(':'); val e = l.indexOf('='); if (c > 0 && (e < 0 || c < e)) l.substring(0, c).trim() + "=" + l.substring(c + 1).trim() else l }
    private val LEVELS = arrayOf("", "min", "low", "normal", "high", "max")
    private val LED = arrayOf("#FF0000", "#00FF00", "#0000FF", "#FFFF00", "#40E0D0", "#800080", "#FFA500", "#FFC0CB", "#FFFFFF")
    /** Android input type numbers. */
    private val INPUT = mapOf(1 to "text", 2 to "number", 3 to "phone", 17 to "url", 18 to "pin", 33 to "email", 129 to "password", 8194 to "decimal", 131073 to "multi", 4098 to "number", 12290 to "decimal")

    private fun OldItem.notify(level: Int, again: Int) { copy("title" to 0, "text" to 1, "icon" to 2, "number" to 3, "again" to again); pick("importance", level, *LEVELS) }
    /** The older web actions also left their answer in global variables. */
    private fun OldItem.webGlobals() { val m = listOf("HTTPD" to "%http_data", "HTTPR" to "%http_code", "HTTPL" to "%http_length").filter { uses(it.first) }; if (m.isNotEmpty()) after += "var.set_many" to mapOf("names" to m.joinToString("\n") { "${it.first}=${it.second}" }) }
    private fun OldItem.outcome(info: String, out: String, value: String) { to(info); if (out.isNotBlank()) after += "var.set" to mapOf("name" to cleanName(out), "to" to value) }
    private fun OldItem.sim(key: String, i: Int) { val v = s(i).trim(); if (v.isNotEmpty()) { if (v.toIntOrNull() != null || '%' in v) set(key, v) else note("Choose the SIM again. It was \"$v\"") } }
    private fun OldItem.unsure(what: String) = note("Check $what. The old file stores only a number for it")
    private fun OldItem.app(key: String, i: Int) { if (s(i).isNotBlank()) set(key, s(i)) }
    private fun OldItem.date(which: String, minutes: String) { before += "date.format" to mapOf("from" to "now", "unit" to "minutes", "offset" to minutes, "out" to "yyyy-MM-dd HH:mm", "var" to which) }

    /** Tests whose results we offer as named outputs. The original stores just the chosen test's number. */
    private fun OldItem.test(info: String, vararg outs: String) {
        val v = s(2); if (isVar(0)) { to(info); note("The test was chosen by a variable. Pick the result you need from this step"); return }
        outcome(info, v, outs.getOrNull(n(0) ?: 0)?.takeIf { it.isNotEmpty() } ?: "%${outs.first().removePrefix("%")}"); unsure("which detail ${v.ifBlank { "the result" }} should get")
    }

    val actions: Map<Int, OldItem.() -> Unit> = buildMap {
        fun on(vararg codes: Int, rule: OldItem.() -> Unit) = codes.forEach { c -> require(put(c, rule) == null) { "Two rules for $c" } }
        // Screens
        on(46) { to("flow.anchor"); s(0); note("Create scene isn't needed. \"${s(0)}\" is made when Show screen opens it") }
        on(47) {
            to("scr.show"); copy("screen" to 0, "locked" to 6); val m = n(1) ?: 0; val mode = when { m <= 3 -> "overlay"; m <= 7 -> "dialog"; else -> "fullscreen" }; set("mode", mode); if (m in 1..3) set("block", true)
            if (mode == "overlay") { listOf("x" to 2, "y" to 3).forEach { (k, i) -> if (isVar(i)) { set(k, s(i)); note("The position came from a variable from 0 to 200. Here it's a percentage") } else set(k, "${(n(i) ?: 100) / 2}%") }; set("drag", false) }
            set("wait", !on(7)); set("share", true); unsure("how this screen opens")
        }
        on(48, 49) { to("scr.hide"); copy("screen" to 0) }
        on(480) { to("scr.hide"); copy("screen" to 0); if (s(0).isBlank()) note("Name the screen to close") }
        on(50) { to("scr.set"); copy("screen" to 0, "element" to 1, "value" to 2); set("prop", "value") }
        on(53) { to("scr.web"); copy("screen" to 0, "element" to 1, "value" to 3); val v = s(3); set("do", when { v.startsWith("javascript:") -> "js"; v.isNotBlank() -> "url"; else -> "reload" }); s(2); unsure("what the web element should do") }
        on(57) { to("scr.place"); copy("screen" to 0, "element" to 1, "x" to 3, "y" to 4, "ms" to 5) }
        on(58) { to("scr.place"); copy("screen" to 0, "element" to 1, "w" to 3, "h" to 4, "ms" to 5) }
        on(60) { to("scr.map"); copy("screen" to 0, "element" to 1, "value" to 2, "label" to 3); set("do", "pin") }
        on(63) { to("scr.map"); copy("screen" to 0, "element" to 1, "value" to 2, "label" to 3); set("do", "unpin") }
        on(64) { to("scr.map"); copy("screen" to 0, "element" to 1, "value" to 3); s(2); set("do", if (',' in s(3) || isVar(3)) "to" else "zoom"); unsure("what the map should do") }
        on(69) { to("scr.add"); copy("screen" to 0, "text" to 3); s(1); set("name", "element"); off("New elements can't be rebuilt from the old format. Choose the kind and name") }
        on(194) { to("scr.check"); copy("screen" to 0, "var" to 2); s(1); unsure("which detail to read") }
        on(195) { to("scr.get"); copy("screen" to 0, "element" to 1, "var" to 3); s(2); set("prop", "value"); unsure("which property to read") }
        on(479) {
            to("scr.show"); copy("screen" to 1, "x" to 4, "y" to 5, "w" to 6, "h" to 7, "block" to 8, "drag" to 16); val m = s(3).trim().lowercase(); set("mode", when { "over" in m -> "overlay"; "dialog" in m -> "dialog"; "full" in m -> "fullscreen"; else -> "default" })
            s(11).toDoubleOrNull()?.let { set("close", Maths.format(it / 1000, 0).toInt().coerceAtLeast(1)) }; set("wait", !on(13)); if (s(2).isNotBlank()) note("Its id was \"${s(2)}\". Screens are found by name here"); if (s(1).trimStart().startsWith("{")) off("This screen was typed in as code. Build it in Screens and choose it here")
        }
        on(482) { to("scr.move"); copy("screen" to 0, "x" to 1, "y" to 2, "w" to 3, "h" to 4) }
        on(483) { to("scr.get"); copy("screen" to 1, "element" to 2); set("prop", s(3).ifBlank { "value" }); set("var", "value"); if (s(2).isBlank()) off("Name the element to read. The original could read them all at once") }
        on(484) { to("scr.wait"); copy("screen" to 1); s(2).toDoubleOrNull()?.let { set("timeout", Maths.format(it / 1000, 0).toInt().coerceAtLeast(1)) } }
        on(485) {
            val a = s(3).trim(); val v = s(5); s(4)
            when (a.lowercase()) { "focus" -> { to("scr.focus"); set("set", "on") }; "play", "pause", "stop" -> { to("scr.video"); set("do", a.lowercase()) }; "toggleplayback" -> { to("scr.video"); set("do", "toggle") }; "seek", "seekto" -> { to("scr.video"); set("do", "seek"); set("value", v.toDoubleOrNull()?.let { Maths.format(it / 1000) } ?: v) }
                "reload" -> { to("scr.web"); set("do", "reload") }; "goback" -> { to("scr.web"); set("do", "back") }; "loadurl" -> { to("scr.web"); set("do", "url"); set("value", v) }
                else -> { to("scr.event"); set("event", a); set("value", v); note("\"$a\" becomes a screen event. Check that it does what you want") } }
            copy("screen" to 1, "element" to 2)
        }
        on(991) { to("scr.event"); copy("screen" to 0, "element" to 1, "event" to 2, "value" to 4) }
        on(155) { to("wid.update"); copy("widget" to 0); set("vars", "label=${s(1)}"); note("Make a widget called \"${s(0)}\" that shows %label") }
        on(152) { to("wid.update"); copy("widget" to 0); set("vars", "icon=${s(1)}"); note("Make a widget called \"${s(0)}\" that shows %icon") }
        on(461) {
            to("wid.update"); copy("widget" to 1, "add" to 16); val m = ArrayList<String>(); if (s(4).isNotBlank()) m += "title=${s(4)}"; val sep = s(17).ifBlank { "," }; s(5).split(sep).map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { i, t -> m += "text${i + 1}=${t.replace('\n', ' ')}" }; s(7).split(sep).map { it.trim() }.filter { it.isNotEmpty() }.forEachIndexed { i, t -> m += "image${i + 1}=$t" }
            set("vars", m.joinToString("\n")); note("Design a widget called \"${s(1)}\" that shows these variables. Its old layout was ${s(2).ifBlank { "Custom" }}")
        }
        on(544) { to("wid.timer"); copy("name" to 0); pick("do", 1, "cancel", "resume", "cancel", "keep"); unsure("what the timer should do"); if (args["do"] == "keep") args["do"] = "resume" }
        on(546) { to("wid.timer"); copy("name" to 0, "s" to 1, "m" to 2); val h = (n(3) ?: 0) + (n(4) ?: 0) * 24; set("h", if (isVar(3)) s(3) else h); set("do", "start") }
        // Dialogs
        on(550) { to("ask.message"); copy("title" to 0, "text" to 1, "timeout" to 4, "locked" to 5); set("b1", "OK"); s(2) }
        on(552) { to("ask.tasks"); copy("text" to 0, "t1" to 2, "t2" to 3, "t3" to 4, "timeout" to 7, "locked" to 8) }
        on(551) { to("ask.list"); copy("title" to 0, "timeout" to 3, "locked" to 4); if (rows.isEmpty()) off("Type the menu's items. They weren't stored in a form that can be read") else { set("items", rows.joinToString("\n") { it.first }); if (rows.any { it.second.isNotEmpty() }) note("Its items ran tasks: ${rows.filter { it.second.isNotEmpty() }.joinToString { "${it.first} ran ${it.second}" }}. Add an If for each after this step") } }
        on(360) { to("ask.input"); copy("title" to 1, "text" to 2, "default" to 3, "timeout" to 4, "select" to 7); if (on(6)) note("The question was HTML. Take the tags out"); val t = s(5).trim(); INPUT[t.toIntOrNull() ?: 1]?.let { set("type", it) }; set("var", cleanName(s(8)).ifEmpty { "input" }); set("must", true) }
        on(595) { to("ask.input"); set("title", s(0).ifBlank { cleanName(s(1)) }); copy("var" to 1, "default" to 3, "timeout" to 6, "locked" to 7); pick("type", 2, "text", "text", "text", "decimal", "number", "password", "phone", "pin") }
        on(390) {
            to("ask.pick"); copy("title" to 2, "default" to 4, "timeout" to 5); s(3); val t = s(1).lowercase()
            set("type", when { "true" in t -> "truefalse"; "yes" in t -> "yesno"; "date" in t && "time" !in t -> "date"; "time" in t -> "time"; "colo" in t -> "color"; "number" in t && "contact" !in t -> "number"; "director" in t || "folder" in t -> "folder"; "file" in t || "image" in t -> "file"; "contact" in t -> "contact"; "app" in t || "launcher" in t -> "app"; "icon" in t -> "icon"; "task" in t -> "task"; "locat" in t -> "place"; else -> { note("\"${s(1)}\" isn't one of our pickers. Choose the closest"); "file" } }); set("var", "input")
        }
        on(391) { to("ask.progress"); copy("title" to 2, "text" to 3); pick("do", 1, "show", "hide"); if (n(4) == 1) copy("progress" to 8, "max" to 9) }
        // Phone
        on(95) { to("phone.screen"); copy("who" to 0); set("allow", "block"); off("This blocked calls you make, which Android no longer lets apps do. Turn it on to block calls you get instead") }
        on(97) { to("phone.screen"); copy("who" to 0); s(1); off("Android no longer lets apps divert calls. Use your operator's call forwarding") }
        on(386) { to("phone.screen"); set("who", "%call_number"); pick("allow", 1, "block", "allow"); copy("reject" to 2, "silence" to 3, "nolog" to 4, "nonote" to 5); note("This makes a rule for the caller, which starts with their next call") }
        on(41) { to("phone.sms"); copy("to" to 0, "text" to 1, "wait" to 4); sim("sim", 3) }
        on(42) { to("phone.sms_data"); copy("to" to 0, "port" to 1, "data" to 2); set("b64", true) }
        on(90) { to("phone.call"); copy("to" to 0, "auto" to 1); sim("sim", 2) }
        on(381) { to("phone.via_app"); copy("to" to 1, "text" to 3); val a = s(2).lowercase(); listOf("whatsapp", "telegram", "signal", "viber").firstOrNull { it in a }?.let { set("app", it) } ?: off("This app isn't one Flowrivo can message through. Send intent may do it"); if (s(1).none { it.isDigit() } && !isVar(1)) note("Type the number with its country code instead of the name") }
        on(363) { to("net.mobile_type"); copy("type" to 0); s(1).trim().toIntOrNull()?.let { set("slot", (it - 1).coerceAtLeast(0)) } }
        on(735) { to("net.mobile_type"); pick("type", 0, "2", "3", "23") }
        // Notifications and sound
        on(523) { to("alert.notify"); notify(5, 6); rows.filter { it.second.isNotEmpty() }.let { b -> if (b.isNotEmpty()) set("buttons", b.joinToString("\n") { "${it.first} = ${it.second}" }); if (b.size < rows.size) note("Its button ${rows.first { it.second.isEmpty() }.first} ran an action of its own. Put that in a task and add the button again") }; if ((n(8) ?: 0) > 0) { pick("led", 7, *LED); copy("rate" to 8) }; copy("ongoing" to 4, "sound" to 9, "vibrate" to 10, "category" to 11, "live" to 13, "short" to 14, "group" to 15) }
        on(525) { to("alert.notify_led"); notify(6, 7); pick("led", 4, *LED); copy("rate" to 5) }
        on(536) { to("alert.notify_vibrate"); notify(5, 6); copy("pattern" to 4) }
        on(538) { to("alert.notify_sound"); notify(5, 6); copy("sound" to 4) }
        on(334) { to("ai.say"); copy("text" to 0, "voice" to 1, "stream" to 2, "pitch" to 3, "async" to 5, "file" to 6, "key" to 7); if (isVar(4)) set("speed", s(4)) else n(4)?.let { set("speed", (it * 10 + 4) / 8) } }
        on(310) { to("snd.mode"); pick("mode", 0, "sound", "vibrate", "silent") }
        on(313) { to("snd.mode"); copy("mode" to 0) }
        on(312) { to("snd.dnd"); copy("mode" to 0, "repeat" to 2); pick("calls", 1, "any", "contacts", "starred", "nobody"); pick("messages", 3, "any", "contacts", "starred", "nobody"); if (s(4).isNotBlank()) { set("alarms", "alarm" in s(4).lowercase()); set("media", "media" in s(4).lowercase()) }; unsure("the Do Not Disturb mode") }
        on(455) { to("media.record"); copy("file" to 0, "source" to 1, "mb" to 2); pick("codec", 3, "amr", "amr", "aac") }
        on(101) {
            to("media.photo"); copy("camera" to 0, "gallery" to 3); val f = s(1).trim(); val dot = f.substringAfterLast('/').contains('.')
            if (f.isNotEmpty()) set("file", (if (dot) f.substringBeforeLast('.') else f) + (if ((n(2) ?: 0) > 0) "_%TIMES" else "") + "." + if (dot) f.substringAfterLast('.') else "jpg")
            if (uses("FOTO")) after += "var.set" to mapOf("name" to "FOTO", "to" to "%photo")
        }
        on(903) { to("ask.voice"); copy("title" to 0, "model" to 1, "lang" to 2, "max" to 3, "timeout" to 4); if (uses("VOICE")) after += "var.set" to mapOf("name" to "VOICE", "to" to "%voices()") }
        // Network
        on(339) { to("net.request"); copy("method" to 1, "url" to 2, "headers" to 3, "body" to 5, "file" to 6, "save" to 7, "timeout" to 8, "trust" to 9, "follow" to 10, "cookies" to 11); set("query", pairs(s(4))) }
        on(118) { to("net.get"); copy("server" to 0, "path" to 1, "data" to 2, "cookies" to 3, "agent" to 4, "timeout" to 5, "mime" to 6, "save" to 7, "trust" to 8); webGlobals() }
        on(116) { to("net.post"); copy("server" to 0, "path" to 1, "data" to 2, "cookies" to 3, "agent" to 4, "timeout" to 5, "mime" to 6, "save" to 7, "trust" to 8); webGlobals() }
        on(117) { to("net.head"); copy("server" to 0, "path" to 1, "data" to 2, "cookies" to 3, "agent" to 4, "timeout" to 5, "trust" to 6); webGlobals() }
        on(351) { to("net.auth"); copy("method" to 1, "client" to 2, "secret" to 3, "auth" to 4, "token" to 5, "force" to 7, "timeout" to 8, "user" to 9, "password" to 10); set("scopes", lines(s(6)).joinToString(" ")); if ((n(1) ?: 0) == 0) note("Add http://127.0.0.1:18765/ as a redirect address where you made the client id") }
        on(173) { to("net.firewall"); copy("apps" to 1); pick("mode", 0, "allow_all", "only", "block", "only"); unsure("whether the apps are blocked or allowed") }
        on(330) { to("net.nfc_write"); copy("data" to 1); val t = s(2).lowercase(); set("type", when { "app" in t -> "app"; "ur" in t -> "url"; else -> "text" }); if (s(1).isBlank()) off("This waited for a tag and read it. Use the NFC tag trigger, or type something to write") }
        on(332) { to("loc.mode"); pick("mode", 0, "off", "on", "toggle") }
        on(341) { test("net.info", "%net_type", "%net_mobile", "", "%net_bssid", "%net_rssi", "%net_ssid", "", "", "", "%net_ip") }
        // Location
        on(902) { to("loc.get"); pick("source", 0, "gps", "network", "any"); copy("timeout" to 1); set("last", false); if (on(2)) note("The original carried on while it looked. This waits for the place") }
        on(119) { to("loc.map"); copy("mode" to 0, "zoom" to 3, "label" to 4); val at = s(2); set("to", s(1).ifBlank { at }) }
        // Files
        on(124) { to("file.remount"); s(0); set("path", "/system"); copy("rw" to 1); if ((n(0) ?: 0) > 0) unsure("the partition") }
        on(342) { to("file.info"); copy("file" to 1); val o = s(2); if (o.isNotBlank()) after += "var.set" to mapOf("name" to cleanName(o), "to" to (listOf("%file_exists", "%file_size", "%file_modified", "%file_type", "%file_parent", "%file_md5").getOrNull(n(0) ?: 0) ?: "%file_exists")); unsure("which file detail ${o.ifBlank { "the result" }} should get") }
        on(446) { to("file.info"); copy("file" to 1); if (s(3).isNotBlank() || on(5)) note("The original could look through a whole folder. List files does that here") }
        on(667) {
            to("file.sql"); copy("file" to 1, "args" to 5, "div" to 7, "var" to 8); if (on(9)) note("The original read it as root. Copy the file somewhere Flowrivo can read first"); val q = s(4); val table = s(2)
            val full = table.isBlank() || Regex("^\\s*(select|insert|update|delete|create|alter|with|pragma)\\b", RegexOption.IGNORE_CASE).containsMatchIn(q)
            set("sql", if (full) q else "SELECT ${s(3).ifBlank { "*" }} FROM $table" + (if (q.isBlank()) "" else " WHERE $q") + (if (s(6).isBlank()) "" else " ORDER BY ${s(6)}"))
            set("write", Regex("^\\s*(insert|update|delete|create|alter)\\b", RegexOption.IGNORE_CASE).containsMatchIn(args["sql"].orEmpty())); if (s(1).startsWith("content:")) off("Use Read content provider for this address")
        }
        on(407) { to("ask.photos"); copy("max" to 1, "copy" to 3); set("mime", s(2).trim().let { if (it.startsWith("video")) "video/*" else if (it.startsWith("image")) "image/*" else "*/*" }) }
        // Images and media
        on(343) { test("media.now", "%np_title", "%np_artist", "%np_album", "%np_duration", "%np_position") }
        on(156) { to("media.midi"); copy("beat" to 2, "score" to 3); s(0); note("Notes are written differently here, such as C4:2") }
        // Apps
        on(344) { test("app.info", "%app_label", "%app_pkg", "%app_code", "%app_version", "%app_installed"); set("app", s(1)) }
        on(815) { to("app.list"); copy("match" to 1, "var" to 2); set("system", true); set("type", "pkg"); if ((n(0) ?: 0) > 0) unsure("whether you want package names or app names") }
        // System
        on(16, 248) { to("disp.off") }
        on(249) { to("ui.button"); set("button", "screenshot") }
        on(245) { to("ui.button"); set("button", "back") }
        on(246) { to("ui.button"); set("button", "power") }
        on(219) { to("disp.shade"); set("set", "quick") }
        on(512) { to("disp.shade"); pick("set", 0, "open", "close") }
        on(316) { to("disp.density"); copy("size" to 0); if (s(1).isNotBlank()) { set("size", "custom"); copy("dpi" to 1) } }
        on(701) { to("ui.key"); pick("key", 0, "DPAD_UP", "DPAD_DOWN", "DPAD_LEFT", "DPAD_RIGHT", "DPAD_CENTER"); copy("times" to 1) }
        on(703) { to("ui.key"); copy("key" to 0) }
        on(702) { to("ui.type"); copy("text" to 0, "repeat" to 1) }
        on(328) { to("ui.keys"); copy("keys" to 1, "gap" to 2) }
        on(165) { to("sys.alarm_cancel"); (0..2).forEach { s(it) }; if (s(3).isNotBlank()) { set("mode", "label"); copy("label" to 3) } else if ((n(1) ?: 0) + (n(2) ?: 0) > 0 || isVar(1) || isVar(2)) { set("mode", "time"); copy("h" to 1, "m" to 2) } else set("mode", "next"); unsure("which alarm this dismisses") }
        on(431) { to("sys.accessibility"); val more = s(3); set("service", s(2).ifBlank { more }); val a = n(1) ?: 0; pick("do", 1, "start", "stop", "stop_all", "start", "stop", "query", "toggle"); if (a == 3 || a == 4) note("Flowrivo doesn't restart services by itself. This turns it ${if (a == 3) "on" else "off"} once") }
        on(379) {
            val yes = on(4); val a = n(1) ?: 0; if (a in setOf(1, 2, 3, 4, 8, 9)) copy("app" to 2)
            when (a) {
                1 -> { to("sys.device_owner"); set("do", if (yes) "hide" else "unhide") }; 2 -> { to("sys.device_owner"); set("do", if (yes) "suspend" else "unsuspend") }; 3 -> { to("app.close"); set("force", true) }; 4 -> to("app.clear_data"); 5 -> { to("sys.device_owner"); set("do", "reboot") }
                6 -> { to("sys.device_owner"); set("do", if (yes) "restrict" else "unrestrict"); copy("restriction" to 5) }; 8 -> { to("app.uninstall"); set("silent", true) }; 9 -> { to("app.permission"); copy("perm" to 6); set("do", if (yes) "grant" else "revoke") }; 10 -> { to("sys.device_owner"); set("do", "give_up") }
                11 -> { to("sys.device_owner"); set("do", "check") }; else -> { to("sys.device_owner"); set("do", "check"); s(3); off("This called a system function by name (${s(3).take(60)}). Use Java code for that") }
            }
        }
        on(915) { to("code.shell"); val c = "/sys/devices/system/cpu/cpu${n(0) ?: 0}/cpufreq"; set("as", "root"); set("cmd", listOf("scaling_governor" to 1, "scaling_min_freq" to 2, "scaling_max_freq" to 3).filter { s(it.second).isNotBlank() && s(it.second) != "0" }.joinToString("; ") { "echo ${s(it.second)} > $c/${it.first}" }.ifEmpty { "cat $c/scaling_governor" }); note("Check the frequencies. They were stored as list positions") }
        on(999) { to("sys.light"); set("path", s(0).let { if (it.startsWith("/")) it else "/sys/class/leds/$it/brightness" }); copy("value" to 1) }
        on(123) { to("code.shell"); copy("cmd" to 0, "timeout" to 1, "out" to 3, "err" to 4, "code" to 5); if ((n(1) ?: 0) == 0 && !isVar(1)) { copies.remove("timeout"); set("timeout", 120) }; if (on(2)) set("as", "root") else if (on(8)) set("as", "shell") }
        on(112) { to("code.termux"); copy("path" to 0, "terminal" to 1); set("args", list(s(2)).joinToString("\n")); note("The original ran it in SL4A. This needs the script in Termux") }
        on(664) { to("code.java"); val f = s(2).substringBefore('\n').substringBefore('(').trim().substringBefore(' '); val o = s(1); val r = cleanName(s(0)); set("code", (if (r.isNotEmpty()) "return " else "") + "$o.$f(${(3..9).map { s(it) }.filter { it.isNotBlank() }.joinToString(", ")});"); if (r.isNotEmpty()) set("var", r); off("Check this line of Java. Objects aren't kept between steps here, so join steps that share one") }
        on(665) { to("code.java"); s(0); set("code", "// ${s(1)}"); off("Objects aren't kept between steps here, so there's nothing to manage") }
        on(349) { test("sys.info", "%sys_android_id", "%sys_user") }
        on(348) { test("disp.info", "%disp_rotate", "%disp_orientation", "%disp_resolution", "%disp_dpi", "%disp_locked") }
        on(346) { to("phone.lookup"); set("q", s(1)); val o = s(2); if (o.isNotBlank()) after += "var.set" to mapOf("name" to cleanName(o), "to" to (listOf("%contact_name", "%contact_emails(1)").getOrNull(n(0) ?: 0) ?: "%contact_name")); unsure("which contact detail ${o.ifBlank { "the result" }} should get") }
        on(347) { to("fl.info"); copy("match" to 1, "var" to 2); s(0); unsure("which list you want") }
        on(345) { to("var.test"); copy("data" to 1, "var" to 2); s(0); set("type", "length"); if ((n(0) ?: 0) > 0) unsure("which test to use") }
        // Calendar
        on(464) {
            to("cal.edit"); val a = s(1).lowercase(); set("do", when { "del" in a || "rem" in a -> "delete"; "up" in a || "edit" in a -> "update"; else -> "add" }); copy("calendar" to 2, "id" to 3, "title" to 4, "text" to 5, "allday" to 6, "start" to 7, "end" to 8, "organizer" to 9, "place" to 10, "color" to 12); if ("free" in s(11).lowercase()) set("free", true)
        }
        on(567) {
            to("cal.edit"); set("do", "add"); copy("calendar" to 1, "title" to 2, "text" to 3, "place" to 4, "free" to 5, "allday" to 6); val t = s(0).split('/').map { it.trim() }; val at = t[0].ifEmpty { "0" }; val len = t.getOrNull(1).orEmpty().ifEmpty { "60" }
            date("event_start", at); date("event_end", if ('%' in at + len) "$at+$len" else "${(at.toIntOrNull() ?: 0) + (len.toIntOrNull() ?: 60)}"); set("start", "%event_start"); set("end", "%event_end")
        }
        on(465) { to("cal.reminder"); val a = s(1).lowercase(); set("do", if ("del" in a || "rem" in a) "delete" else "add"); copy("event" to 2, "id" to 3, "minutes" to 4); val m = s(5).lowercase(); set("how", if ("mail" in m) "2" else if ("sms" in m) "3" else "1") }
        on(467) { to("cal.guest"); val a = s(1).lowercase(); set("do", when { "del" in a || "rem" in a -> "delete"; "up" in a -> "status"; else -> "add" }); copy("event" to 2, "id" to 3, "name" to 4, "email" to 5); val m = s(6).lowercase(); set("status", when { "dec" in m -> "2"; "tent" in m || "may" in m -> "4"; else -> "1" }); val r = s(7).lowercase(); set("role", when { "organi" in r -> "2"; "perf" in r -> "3"; "speak" in r -> "4"; else -> "1" }); val k = s(8).lowercase(); set("kind", when { "opt" in k -> "2"; "res" in k -> "3"; else -> "1" }) }
        on(463) { to("cal.edit_app"); copy("id" to 3, "title" to 4, "text" to 5, "start" to 6, "end" to 7); if ("add" in s(2).lowercase()) { copies.remove("id"); set("id", "") } }
        // Variables
        on(126) { to("flow.return"); copy("value" to 0, "stop" to 1); if (on(2)) note("The original also passed variables back. Turn on Share this task's variables where the task is run") }
        on(130) { to("flow.run_task"); copy("task" to 0, "par1" to 2, "par2" to 3, "result" to 4, "pass" to 6, "only" to 7, "clear" to 8, "overwrite" to 9); if (on(5)) after += "flow.stop" to emptyMap() }
        on(394) {
            to("date.format"); pick("from", 1, "format", "now", "millis", "seconds", "auto", "millis", "seconds"); copy("in" to 2, "infmt" to 3, "unit" to 10, "offset" to 11, "zone" to 12); if ((n(1) ?: 0) >= 5 && s(12).isBlank()) set("zone", "UTC"); if (args["from"] == "format" && s(3).isBlank()) set("from", "auto")
            val outs = s(5).let { o -> if (o.isEmpty()) emptyList() else o.split(s(6).ifEmpty { "," }) }; val names = list(s(7)).map(::cleanName); if (outs.isNotEmpty()) set("out", outs[0]); set("var", names.firstOrNull() ?: "formatted")
            outs.drop(1).forEachIndexed { i, o -> after += "date.format" to mapOf("from" to "seconds", "in" to "%dt_seconds", "out" to o, "var" to (names.getOrNull(i + 1) ?: "formatted${i + 2}")) }; if (s(4).isNotEmpty()) note("The original read several dates at once. This reads the first")
        }
        on(488) { to("json.format"); copy("json" to 1); set("format", if (s(2).lowercase().startsWith("min")) "mini" else "pretty"); s(3).toIntOrNull()?.let { set("indent", it) }; val v = s(1).trim(); set("var", if (on(4) && VAR_NAME.matches(cleanName(v)) && v.startsWith("%")) cleanName(v) else "json") }
        on(393) { to("list.merge"); copy("names" to 1, "type" to 2, "by" to 3, "format" to 4, "expand" to 7); val v = cleanName(s(5)).removeSuffix("()").ifEmpty { "merged" }; set("var", v); if (s(6).isNotEmpty()) { set("joiner", s(6)); set("joined", v) } }
        on(392) { to("var.structure"); copy("name" to 1); val t = s(2).lowercase(); set("type", when { "json" in t -> "json"; "xml" in t || "html" in t -> "html"; "csv" in t -> "csv"; t.isBlank() || "auto" in t -> "auto"; else -> "text" }) }
        // Flowrivo itself
        on(133) { to("fl.setting"); s(0); set("name", ""); set("value", s(1)); off("Our settings have other names. Choose one, or delete this step") }
        on(134) { to("fl.quick"); copy("search" to 0) }
        on(139) { to("fl.engine"); set("do", "off") }
        on(430) { to("fl.engine"); set("do", "restart") }
        on(140) { to("fl.icon"); set("icon", s(1)); s(0); off("There are no icon sets to swap. Icons follow your theme by themselves") }
        on(147) { to("fl.open"); s(0); set("page", "settings") }
        on(148, 452) { to("fl.open"); set("page", "activity") }
        on(454) { to("fl.open"); set("page", "home") }
        on(153) { to("fl.import"); s(0); s(1); set("from", "text"); set("text", s(2).let { if (it.startsWith("%") || it.isBlank()) it else "%$it" }) }
        on(157) { to("fl.tile"); copy("label" to 0, "icon" to 1, "collapse" to 2); set("slot", 1); off("Choose a free tile number, so this doesn't replace another tile") }
        on(158) { to("fl.tile_clear"); s(0); set("slot", 1); off("Choose the number of the tile called \"${s(0)}\"") }
        on(162) {
            to("fl.tile"); if (isVar(0)) { set("slot", s(0)); note("Tile numbers start at 1 here") } else set("slot", (n(0) ?: 0) + 1); copy("tap" to 1, "locked" to 3, "long" to 4, "double" to 5, "subtitle" to 6, "icon" to 7, "label" to 8, "collapse" to 13); pick("state", 2, "on", "off", "off"); unsure("whether the tile looks on or off")
            if ((9..12).any { s(it).isNotBlank() }) note("Tiles run tasks here. Put the commands in a task: ${(9..12).map { s(it) }.filter { it.isNotBlank() }.joinToString()}")
        }
        on(365) {
            val f = s(1).trim(); val name = f.substringBefore('('); val a = f.substringAfter('(', "").substringBeforeLast(')').split(',').map { it.trim() }; val key = name.lowercase()
            when {
                key == "addthrottlenotifications" -> { to("alert.throttle"); set("do", "add"); set("seconds", a.getOrElse(0) { "60" }); set("app", a.getOrElse(1) { "" }) }
                key == "removethrottlenotifications" -> { to("alert.throttle"); set("do", "remove"); set("app", a.getOrElse(0) { "" }) }
                "wakeonlan" in key || key == "wol" -> { to("net.wake"); set("mac", a.firstOrNull { ':' in it || '-' in it }.orEmpty()) }
                "shizuku" in key -> to("sys.info")
                "uninstall" in key -> { to("app.uninstall"); set("app", a[0]) }
                "uuid" in key || "guid" in key -> to("sys.uuid")
                else -> { to("flow.anchor"); off("There's no match for $f. Look for an action that does the same") }
            }
        }
        // Google Drive
        on(327) { to("drive.sign_in"); copy("full" to 2); s(1) }
        on(321) { to("drive.upload"); copy("file" to 2, "name" to 3, "folder" to 4, "text" to 5, "replace" to 6, "share" to 7, "mime" to 8) }
        on(324) { to("drive.list"); copy("by" to 2, "kind" to 3, "folder" to 4, "query" to 5) }
        on(325) { to("drive.trash"); copy("do" to 2, "by" to 3, "id" to 4, "folder" to 5); set("name", s(6).ifBlank { s(7) }) }
        on(326) { to("drive.download"); copy("by" to 2, "id" to 3, "folder" to 4, "name" to 5, "to" to 6) }
    }

    private val COND_OPS = arrayOf("EQ", "NEQ", "MATCHES", "NOT_MATCHES", "REGEX", "NOT_REGEX", "LT", "GT", "EQ", "NEQ", "EVEN", "ODD", "SET", "NOT_SET")

    val states: Map<Int, OldItem.() -> Unit> = buildMap {
        put(7) { to("place.cell"); fun ids(s: String): String { return lines(s).map { it.removeSuffix("<").trim().substringBefore('/').trim() }.joinToString(",") }; set("cells", ids(s(0))); set("ignore", ids(s(1))); note("Learn the towers again if this never turns on. Tower names are written a little differently") }
        put(103) { to("sensor.light"); s(0); s(1); set("from", 0); set("to", if ((n(1) ?: 100) >= 100) 100_000 else (n(1) ?: 0) * 10); note("The light range was a percentage of what the old phone had seen (${s(0)} to ${s(1)}). Set it in lux") }
        put(105) { to("hw.media_key"); pick("button", 0, "play", "previous", "next", "rewind", "forward", "pause"); copy("grab" to 2) }
        put(165) { to("var.is"); copy("name" to 0, "value" to 2); pick("op", 1, *COND_OPS) }
        put(190) { to("sensor.reading"); copy("type" to 1, "ms" to 2); copy("angles" to 4); s(3) }
    }

    val events: Map<Int, OldItem.() -> Unit> = buildMap {
        put(216) { to("hw.search_long") }
        put(201) { to("hw.search_long"); copy("app" to 0, "url" to 1, "text" to 2) }
        put(462) { to("app.tapped"); copy("label" to 0); s(1); pick("press", 2, "any", "short", "long"); pick("state", 3, "any", "off", "on") }
        put(599) { to("sys.intent"); copy("action" to 0, "scheme" to 3, "mime" to 4); set("cat1", INTENT_CATS.getOrNull(n(1) ?: 0)); set("cat2", INTENT_CATS.getOrNull(n(2) ?: 0)) }
        put(2087) { to("hw.fingerprint"); copy("left" to 1, "right" to 2, "up" to 3, "down" to 4) }
        put(2089) { to("net.http"); copy("port" to 1, "path" to 3, "quick" to 4, "timeout" to 5); set("method", s(2).trim().uppercase().let { m -> if (m in setOf("GET", "POST", "HEAD", "PUT", "PATCH", "DELETE")) m else { if (m.isNotEmpty()) note("The method was \"$m\". This accepts any"); "any" } }); set("wifi", on(6)) }
        put(2096) { to("sensor.sleep_change"); s(1); copy("light" to 2, "still" to 3) }
        put(3000) { to("sensor.gesture"); s(0); note("Recorded gestures can't be brought over. Type the movement, such as right,up,left") }
        put(3001) { to("sensor.shake"); copy("axis" to 0); set("force", if (isVar(1)) s(1) else 5 - (n(1) ?: 2).coerceIn(0, 4)) }
    }
    private val INTENT_CATS = listOf("", "DEFAULT", "ALTERNATIVE", "BROWSABLE", "CAR_DOCK", "DESK_DOCK", "HOME", "INFO", "LAUNCHER", "PREFERENCE", "SELECTED_ALTERNATIVE", "TAB", "TEST", "CARDBOARD").map { if (it.isEmpty()) "" else if (it == "CARDBOARD") "com.google.intent.category.$it" else "android.intent.category.$it" }

    /** Our output names in the order the original numbered them: `%evtprm1`, `%evtprm2`… */
    val eventParams: Map<Int, List<String>> = buildMap {
        put(6, listOf("call_number", "call_name")); put(2003, listOf("call_number", "call_name")); put(7, listOf("sms_type", "sms_from", "sms_text", "sms_sim", "sms_text")); put(8, listOf("sms_from", "sms_port", "sms_data"))
        put(2005, listOf("sms_to")); put(2010, listOf("sms_to")); put(461, listOf("napp", "ntitle", "ntext", "nsub", "nbig", "nbig", "ncategory")); put(464, listOf("napp", "ntitle", "ntext", "nsub", "nbig")); put(2000, listOf("napp", "ntitle"))
        listOf(220, 222, 224, 226, 228, 230).forEach { put(it, listOf("file")) }; put(203, listOf("level")); put(309, listOf("steps")); put(450, listOf("app_name", "app")); put(451, listOf("app")); put(453, listOf("app_name", "app")); put(462, listOf("tap_text")); put(463, listOf("win_title"))
        put(599, listOf("intent_action")); put(303, listOf("timer")); put(134, listOf("path")); put(2075, listOf("type", "name", "value")); put(2076, listOf("nfc_id", "nfc_payload")); put(2079, listOf("key")); put(3050, listOf("name", "value")); put(3060, listOf("name")); put(425, listOf("mail_from", "mail_subject")); put(201, listOf("assist_app", "assist_url", "assist_text"))
    }

    /** Result variables whose names differ, by the action that makes them. */
    val outputs: Map<Int, Map<String, String>> = buildMap {
        put(339, mapOf("http_response_code" to "http_code", "http_file_output" to "http_file", "http_response_length" to "http_length"))
        put(377, mapOf("selected_button" to "button", "td_button" to "button"))
        put(378, mapOf("ld_selected" to "selected", "ld_selected_index" to "selected_index", "ld_button" to "button", "selected_button" to "button"))
        put(551, mapOf("tap_label" to "item", "tap_index" to "selected_index1"))
        val place = mapOf("gl_coordinates" to "loc", "gl_latitude" to "loc_lat", "gl_longitude" to "loc_lon", "gl_coordinates_accuracy" to "loc_accuracy", "gl_altitude" to "loc_altitude", "gl_speed" to "loc_speed", "gl_bearing" to "loc_bearing", "gl_time_seconds" to "loc_time", "gl_map_url" to "loc_map"); put(366, place); put(902, place)
        put(368, mapOf("pl_coordinates" to "place", "pl_latitude" to "place_lat", "pl_longitude" to "place_lon"))
        put(364, mapOf("an_time" to "alarm_clock", "an_package" to "alarm_app")); put(488, mapOf("fj_formatted" to "json")); put(478, mapOf("wfc_command" to "command")); put(402, mapOf("cl_text" to "clip"))
        put(335, mapOf("app_name" to "app_label", "app_package" to "app_pkg", "app_version_name" to "app_version", "app_version_code" to "app_code"))
        put(394, mapOf("dt_day_of_month" to "dt_day", "dt_month_of_year" to "dt_month", "dt_hour_of_day" to "dt_hour", "dt_day_of_week_name" to "dt_weekday", "dt_week_of_year" to "dt_week", "dt_is_leap_year" to "dt_leap"))
    }
    val eventOutputs: Map<Int, Map<String, String>> = mapOf(
        2078 to mapOf("app_package" to "app"), 2084 to mapOf("an_time" to "alarm_clock", "an_package" to "alarm_app"), 2097 to mapOf("cl_text" to "clip"),
        2089 to mapOf("http_request_id" to "http_id", "http_request_method" to "http_method", "http_request_path" to "http_path", "http_request_query" to "http_query", "http_request_body" to "http_body", "http_request_headers" to "http_headers", "http_request_files" to "http_file"),
        2101 to mapOf("rs_text" to "share_text", "rs_subject" to "share_subject", "rs_files" to "share_files", "rs_mime_type" to "share_type", "rs_package" to "share_app"),
    )
    /** What tasks behind a screen element could read. */
    val sceneOutputs = mapOf("new_val" to "value", "old_val" to "old_value", "tap_label" to "value", "tap_index" to "index", "select_labels" to "selected", "select_indices" to "selected_index", "key_name" to "value", "coord" to "value", "label" to "value", "url" to "value", "scene_name" to "screen", "element_name" to "element", "event_type" to "event")

    /** Built-in variables we have under another name. */
    val globals = mapOf("LOCN" to "LOC", "LOCNACC" to "LOCACC", "LOCNTMS" to "LOCTMS", "NIGHT" to "DARK", "KEYG" to "LOCKED", "MUTED" to "MIC", "SILENT" to "RINGER")
    /** The same state in our words, used when a condition compares one of [globals] with fixed text. */
    val globalValues = mapOf("KEYG" to mapOf("on" to "true", "off" to "false"), "MUTED" to mapOf("on" to "true", "off" to "false"), "SILENT" to mapOf("off" to "sound", "on" to "silent"), "INTERRUPT" to mapOf("all" to "off"))
    /** Lists that began and ended with a comma, so `*,Name,*` always matched. */
    val commaLists = setOf("PACTIVE", "PENABLED", "TRUN")
    /** Built-ins with no equivalent yet, with what to use instead. Checked against the app's own list by a test. */
    val lacking = mapOf(
        "CPUFREQ" to "Read it with Shell command", "CPUGOV" to "Read it with Shell command", "DEVTID" to "Android no longer lets apps read it", "ECC" to "Android has no general way to read email", "MMSRS" to "Picture message subjects aren't available",
        "PNUM" to "Phones rarely know their own number", "SIMNUM" to "Android no longer lets apps read it", "TETHER" to "Use Network info", "WIMAX" to "WiMAX no longer exists",
    )
    /** Settings that went back by themselves when a profile ended, and that "Put settings back afterwards" covers. Tasks and scripts can hide such a step too. */
    val putBack = setOf(303, 304, 305, 306, 307, 308, 310, 312, 313, 808, 810, 812, 822, 136, 177, 256, 259, 331, 988, 130, 129, 131)
    /** The ones it can't put back, or only with help. Android lets a shell start a hotspot, but under a new name and password. Tethering shares its setting with whatever else the cable does. The wallpaper would need a copy of the picture. */
    val notPutBack = mapOf(425 to "Wi-Fi", 294 to "Bluetooth", 113 to "the hotspot", 114 to "USB tethering", 989 to "the dark theme", 109 to "the wallpaper")
    /** The ones it does put back once there's a shell or the right permission: Wi-Fi, Bluetooth, dark theme, Battery Saver and location. */
    val switches = setOf(425, 294, 989, 175, 332)
    /** Set by a step in the original. We add the step only when a file reads them. */
    val madeByUs = setOf("HTTPD", "HTTPR", "HTTPL", "FOTO", "VOICE")
}
