package com.riyadm.flowrivo.core

/** Turns specs and arguments into short sentences for lists, previews and logs. */
object Explain {
    fun value(f: Field, raw: String, names: (FieldType, String) -> String? = { _, _ -> null }): String = when (f.type) {
        FieldType.CHOICE -> f.choices.firstOrNull { it.id == raw }?.label ?: raw
        FieldType.SWITCH -> if (truthy(raw)) "on" else "off"
        FieldType.DAYS -> days(raw)
        FieldType.VARIABLE -> if (raw.isBlank()) "" else "%" + cleanName(raw)
        else -> names(f.type, raw) ?: raw
    }

    /** The one or two arguments that say most about a step. */
    fun args(fields: List<Field>, args: Map<String, String>, names: (FieldType, String) -> String? = { _, _ -> null }, limit: Int = 3): String {
        fun visible(f: Field) = f.showIf?.let { (k, v) -> (args[k] ?: fields.firstOrNull { it.key == k }?.default.orEmpty()) in v } ?: true
        return fields.asSequence().filter(::visible)
            .filter { f -> val a = args[f.key]; !a.isNullOrBlank() && (a != f.default || f.required || f.type == FieldType.CHOICE && !f.advanced) }
            .map { f ->
                val v = value(f, args[f.key]!!, names).replace('\n', ' ').take(80)
                when (f.type) { FieldType.SWITCH -> if (truthy(args[f.key]!!)) f.label.lowercase() else "not ${f.label.lowercase()}"; FieldType.NUMBER, FieldType.SLIDER -> "${f.label.lowercase()} $v${if (f.unit.isNotEmpty()) " ${f.unit}" else ""}"; else -> v }
            }.filter { it.isNotBlank() }.take(limit).joinToString(" · ")
    }

    private val DAY = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    private fun dayNumbers(raw: String) = raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSortedSet()
    fun days(raw: String): String {
        val s = dayNumbers(raw)
        return when {
            s.isEmpty() || s.size == 7 -> "every day"
            s == sortedSetOf(1, 2, 3, 4, 5) -> "weekdays"
            s == sortedSetOf(6, 7) -> "weekends"
            else -> s.joinToString { DAY[it - 1] }
        }
    }

    /** What sets a flow off, as the words that follow "When". */
    fun trigger(node: TriggerNode, spec: (String) -> TriggerSpec?, names: (FieldType, String) -> String? = { _, _ -> null }): String = Phrases(spec, names).of(node)

    /** The whole flow in one line: "When it's between 22:30 and 07:00, every day, quiet nights". */
    fun sentence(node: TriggerNode, task: String?, spec: (String) -> TriggerSpec?, names: (FieldType, String) -> String? = { _, _ -> null }): String {
        val name = task?.trim().orEmpty()
        // Names that start with initials, such as "HTTP ping", keep their capitals.
        val then = if (name.getOrNull(1)?.isUpperCase() == true) name else name.replaceFirstChar { it.lowercaseChar() }
        return "When " + trigger(node, spec, names) + if (then.isEmpty()) "" else ", $then"
    }

    /** One trigger as a full sentence, or nothing when its title already says it all. */
    fun detail(l: TriggerNode.Leaf, spec: (String) -> TriggerSpec?, names: (FieldType, String) -> String? = { _, _ -> null }): String =
        if (Phrases.isPlain(l.type) && !l.invert && l.holdSec == 0) "" else Phrases(spec, names).alone(l).replaceFirstChar { it.uppercaseChar() }

    fun span(sec: Int): String {
        fun part(n: Int, w: String) = if (n == 0) null else "$n $w${if (n == 1) "" else "s"}"
        return listOfNotNull(part(sec / 3600, "hour"), part(sec % 3600 / 60, "minute"), part(sec % 60, "second")).joinToString(" ").ifEmpty { "0 seconds" }
    }
}

/** Wording for triggers. Common ones have their own phrase, the rest fall back to their title and settings. */
private class Phrases(val spec: (String) -> TriggerSpec?, val names: (FieldType, String) -> String?) {
    /** [tail] is a short form that can hang off the end of a sentence, such as " on weekdays". */
    private data class Words(val full: String, val tail: String? = null)

    fun of(node: TriggerNode): String = when (node) { is TriggerNode.Leaf -> leaf(node).full; is TriggerNode.Group -> group(node, true) }

    /** In a row of its own a day reads better as "On weekdays" than "It's a weekday". */
    fun alone(l: TriggerNode.Leaf): String = leaf(l).let { it.tail?.trim(',', ' ') ?: it.full }

    private fun group(g: TriggerNode.Group, top: Boolean): String {
        val kids = g.children.filter { it !is TriggerNode.Group || it.leaves().isNotEmpty() }
        if (kids.isEmpty()) return "something happens"
        if (kids.size == 1 && g.mode != GroupMode.NONE) return kids[0].let { if (it is TriggerNode.Group) group(it, top) else leaf(it as TriggerNode.Leaf).full }
        return when (g.mode) {
            GroupMode.ALL -> {
                val all = kids.map { it to if (it is TriggerNode.Leaf) leaf(it) else Words(group(it as TriggerNode.Group, false)) }
                val main = all.filter { it.second.tail == null }.ifEmpty { all.take(1) }
                val tails = all.filter { it !in main }.mapNotNull { it.second.tail }
                val loose = all.any { (n, w) -> n is TriggerNode.Group || " and " in w.full }
                join(main.map { it.second.full }, "and", loose) + tails.joinToString("")
            }
            GroupMode.ANY -> { val p = kids.map(::of1); if (!top && p.size == 2) "either ${p[0]} or ${p[1]}" else join(p, "or", kids.any { it is TriggerNode.Group }) }
            GroupMode.ONE -> "only one of these is true: " + kids.joinToString("; ", transform = ::of1)
            GroupMode.NONE -> if (kids.size == 1 && kids[0] is TriggerNode.Leaf) leaf((kids[0] as TriggerNode.Leaf).let { it.copy(invert = !it.invert) }).full else "none of these is true: " + kids.joinToString("; ", transform = ::of1)
        }
    }
    private fun of1(n: TriggerNode) = if (n is TriggerNode.Group) group(n, false) else leaf(n as TriggerNode.Leaf).full
    private fun join(l: List<String>, word: String, loose: Boolean = false) = if (l.size == 1) l[0] else l.dropLast(1).joinToString(", ") + (if (loose || l.size > 2 && word == "and") ", " else " ") + "$word " + l.last()

    private fun leaf(l: TriggerNode.Leaf): Words {
        val s = spec(l.type); val w = words(l, s, !l.invert)
        return if (l.holdSec > 0) Words("${w.full} for ${Explain.span(l.holdSec)}") else w
    }

    private fun words(l: TriggerNode.Leaf, s: TriggerSpec?, yes: Boolean): Words {
        PLAIN[l.type]?.let { p -> val (a, b) = p.split('|').let { it[0] to it.getOrNull(1) }; return Words(if (yes) a else b ?: "it's not the case that $a") }
        fun v(k: String): String = (l.args[k] ?: s?.fields?.firstOrNull { it.key == k }?.default.orEmpty()).trim()
        fun shown(k: String, any: String = "", word: String = "or"): String { val raw = v(k); if (raw.isEmpty()) return any; val t = s?.fields?.firstOrNull { it.key == k }?.type; val n = t?.let { names(it, raw) } ?: raw; return join(n.split(if (t == FieldType.APP || t == FieldType.TIME) ',' else '/').map { it.trim() }.filter { it.isNotEmpty() }.ifEmpty { return any }, word) }
        // "it's" and "you're" take "not" straight after; "X is" becomes "X isn't".
        fun say(t: String): Words = Words(if (yes) t else IS.find(t)?.let { t.replaceRange(it.range, it.value + "not ") } ?: t.replaceFirst(" is ", " isn't "))
        fun range(what: String, unit: String, low: Double, high: Double, a: String = "from", b: String = "to"): Words {
            val x = v(a); val y = v(b); val n = x.toDoubleOrNull(); val m = y.toDoubleOrNull()
            return say(what + when { x == y -> " is at $x$unit"; n != null && n <= low -> " is at $y$unit or less"; m != null && m >= high -> " is at $x$unit or more"; else -> " is between $x and $y$unit" })
        }
        fun days(): Pair<String, String> { val d = dayNumbers(v("days")); return when { d.isEmpty() || d.size == 7 -> "" to ""; d == sortedSetOf(1, 2, 3, 4, 5) -> "a weekday" to " on weekdays"; d == sortedSetOf(6, 7) -> "the weekend" to " at weekends"; else -> join(d.map { DAYS[it - 1] }, "or") to " on " + join(d.map { DAYS[it - 1] }, "and") } }
        fun who(k: String, any: String) = v(k).let { if (it.isEmpty()) any else shown(k) }
        fun quoted(k: String, pre: String) = v(k).let { if (it.isEmpty()) "" else "$pre\"${it.trim('*')}\"" }
        return when (l.type) {
            "time.at" -> Words("it's ${shown("at")}" + days().second)
            "time.between" -> say("it's between ${v("from")} and ${v("to")}")
            "time.every" -> Words(v("every").let { n -> val u = v("unit"); if (n == "1") "another ${u.dropLast(1)} has passed" else "another $n $u have passed" } + if (v("from").isNotEmpty() && v("to").isNotEmpty()) ", between ${v("from")} and ${v("to")}" else "")
            "time.day" -> {
                val (full, tail) = days(); val dates = v("dates").split(',').map { it.trim() }.filter { it.isNotEmpty() }.map { d -> if (d == "last") "the last day" else d.toIntOrNull()?.let { "the " + nth(it) } ?: d }; val months = v("months").split(',', ' ').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..12 }.map { MONTHS[it - 1] }
                val inM = if (months.isEmpty()) "" else " in " + join(months, "or"); val on = if (dates.isEmpty()) tail else " on " + join(dates, "or") + if (months.isEmpty()) " of the month" else ""
                if (yes) Words(("it's " + (if (dates.isNotEmpty()) join(dates, "or") + (if (months.isEmpty()) " of the month" else "") else full.ifEmpty { "any day" }) + inM), (on + inM).ifEmpty { ", every day" })
                else Words("it's not " + (if (dates.isNotEmpty()) join(dates, "or") else full.ifEmpty { "any day" }) + inM)
            }
            "time.sun" -> { val o = v("offset").toIntOrNull() ?: 0; val e = mapOf("sunrise" to "sunrise", "sunset" to "sunset", "dawn" to "first light", "dusk" to "last light")[v("event")] ?: v("event"); Words(if (o == 0) "it's $e" else "it's ${Explain.span(kotlin.math.abs(o) * 60)} ${if (o < 0) "before" else "after"} $e") }
            "time.before_alarm" -> say("it's within ${v("minutes")} minutes of my next alarm")
            "place.near" -> say("you're within ${metres(v("radius"))} of ${v("place").let { if (COORDS.matches(it)) "your chosen place" else it.ifEmpty { "a place" } }}")
            "place.moved" -> Words("you've moved ${metres(v("metres"))}")
            "power.plugged" -> { val by = mapOf("ac" to " from a wall charger", "usb" to " over USB", "wireless" to " wirelessly")[v("source")].orEmpty(); Words(if (yes) "the phone is charging$by" else "the phone isn't charging$by") }
            "power.level" -> range("the battery", "%", 0.0, 100.0)
            "power.temp" -> range("the battery", "°C", -30.0, 100.0)
            "power.saver" -> Words("Battery Saver is " + if (truthy(v("enabled").ifEmpty { "true" }) == yes) "on" else "off")
            "net.wifi" -> say("you're on ${shown("ssid", "Wi-Fi")}")
            "net.wifi_near" -> say("${shown("ssid", "a Wi-Fi network")} is in range")
            "net.bluetooth", "net.nfc" -> Words((if (l.type == "net.nfc") "NFC" else "Bluetooth") + " is " + if ((v("status") != "off") == yes) "on" else "off")
            "net.bt_connected" -> if (v("name").isEmpty() && !yes) Words("no Bluetooth device is connected") else say("${shown("name", "a Bluetooth device")} is connected")
            "net.bt_near" -> if (v("name").isEmpty() && !yes) Words("no Bluetooth device is nearby") else say("${shown("name", "a Bluetooth device")} is nearby")
            "net.bt_event" -> Words("${shown("name", "a Bluetooth device")} " + when (v("what")) { "on", "connect", "connected" -> "connects"; "off", "disconnect", "disconnected" -> "disconnects"; else -> "comes or goes" })
            "net.data_usage" -> Words("you've used ${if (yes) "more" else "less"} than ${v("mb")} MB of ${if (v("network") == "wifi") "Wi-Fi" else "mobile data"} ${if (v("since") == "month") "this month" else "today"}")
            "net.http" -> Words("something calls ${v("path").ifEmpty { "this phone" }}")
            "net.mqtt" -> Words("a message arrives on ${v("topic")}")
            "app.open" -> say("${shown("app", "an app")} is open")
            "app.changed" -> Words(if (v("app").isEmpty()) "you switch apps" else "you switch to ${shown("app")}")
            "app.window" -> Words("a window${quoted("label", " called ")} opens")
            "app.tapped" -> Words("you ${if (truthy(v("long"))) "hold" else "tap"} ${quoted("label", "").ifEmpty { "a button" }}${v("app").let { if (it.isEmpty()) "" else " in ${shown("app")}" }}")
            "note.posted", "note.removed", "note.clicked" -> { val from = who("app", ""); val t = quoted("title", " titled ") + quoted("text", " saying "); val n = if (from.isEmpty()) "a notification$t" else "a notification from $from$t"; Words(when (l.type) { "note.posted" -> "$n arrives"; "note.removed" -> "$n is cleared"; else -> "you open $n" }) }
            "note.showing" -> say("a notification${v("app").let { if (it.isEmpty()) "" else " from ${shown("app")}" }}${quoted("title", " titled ")}${quoted("text", " saying ")} is showing")
            "call.active" -> Words(if (!yes) "you're not on a call" else if (v("number").isEmpty()) "you're on ${mapOf("in" to "an incoming", "out" to "an outgoing")[v("type")] ?: "a"} call" else "you're on a call with ${shown("number")}")
            "call.ringing" -> Words(if (v("number").isEmpty()) "the phone rings" else "${shown("number")} calls")
            "call.missed" -> Words("you miss a call${v("number").let { if (it.isEmpty()) "" else " from ${shown("number")}" }}")
            "call.missed_unseen" -> Words(if (yes) "there's a missed call${v("number").let { if (it.isEmpty()) "" else " from ${shown("number")}" }} you haven't seen" else "you've seen every missed call")
            "sms.received" -> Words("a text${v("from").let { if (it.isEmpty()) "" else " from ${shown("from")}" }}${quoted("text", " saying ")} arrives")
            "sms.unread" -> Words(if (yes) "there's an unread text${v("from").let { if (it.isEmpty()) "" else " from ${shown("from")}" }}" else "every text has been read")
            "phone.signal" -> range("mobile signal", " bars", 0.0, 8.0)
            "cal.event" -> if (yes) Words(if (v("title").isEmpty()) "a calendar event is on" else "${quoted("title", "")} is on your calendar") else Words(if (v("title").isEmpty()) "your calendar is free" else "${quoted("title", "")} isn't on your calendar")
            "display.state" -> Words(when (v("is")) { "off" -> if (yes) "the screen is off" else "the screen is on"; "unlocked" -> if (yes) "the phone is unlocked" else "the phone is locked"; else -> if (yes) "the screen is on" else "the screen is off" })
            "display.unlock_failed" -> Words(v("times").let { if (it == "1" || it.isEmpty()) "someone gets the unlock wrong" else "someone gets the unlock wrong $it times" })
            "display.orientation" -> Words("the screen is " + if ((v("is") == "landscape") == yes) "sideways" else "upright")
            "hw.headset" -> Words(if (yes) "wired headphones are plugged in" else "no wired headphones are plugged in")
            "hw.usb" -> Words(if (yes) "a USB device is connected" else "no USB device is connected")
            "hw.dock" -> say("the phone is in a ${v("type").takeIf { it == "car" || it == "desk" }?.let { "$it " }.orEmpty()}dock")
            "hw.key" -> Words("you press ${shown("key").replace('_', ' ')}")
            "hw.volume_long" -> Words("you hold ${mapOf("up" to "volume up", "down" to "volume down")[v("key")] ?: "a volume key"} with the screen off")
            "media.playing" -> say(if (v("app").isEmpty()) "something is playing" else "${shown("app")} is playing").let { if (!yes && v("app").isEmpty()) Words("nothing is playing") else it }
            "media.track" -> Words("${quoted("track", "").ifEmpty { "a new track" }} starts${v("app").let { if (it.isEmpty()) "" else " in ${shown("app")}" }}")
            "file.photo" -> Words("a new picture lands in ${v("folder").ifEmpty { "your gallery" }}")
            "file.low" -> Words("free space drops below ${v("mb")} MB")
            "sensor.face" -> say(when (v("is")) { "down" -> "the phone is face down"; "up" -> "the phone is face up"; "standing" -> "the phone is standing up"; "upside" -> "the phone is upside down"; else -> "the phone is on its side" })
            "sensor.light" -> range("the light", " lux", 0.0, 1e9); "sensor.pressure" -> range("air pressure", " hPa", 0.0, 1e9); "sensor.temp" -> range("the air", "°C", -90.0, 1e9); "sensor.humidity" -> range("humidity", "%", 0.0, 100.0); "sensor.heart" -> range("your heart rate", " bpm", 0.0, 220.0); "sensor.compass" -> range("the compass", "°", -1.0, 361.0)
            "sensor.steps" -> Words("you walk another ${v("steps")} steps")
            "sensor.sleep_change" -> Words(if (v("what") == "wake") "you wake up" else "you fall asleep")
            "sensor.activity" -> say(when (v("is")) { "vehicle" -> "you're in a vehicle"; "foot" -> "you're on foot"; "run" -> "you're running"; "walk" -> "you're walking"; "still" -> "you're still"; else -> "you're ${v("is")}" })
            "var.is" -> { val op = Op.entries.firstOrNull { it.name == v("op") } ?: Op.EQ; val r = v("value"); val base = "%${cleanName(v("name"))} ${op.label}" + if (op.unary || r.isEmpty()) "" else " $r"; Words(if (yes) base else "it's not true that $base") }
            "var.changed" -> Words("%${cleanName(v("name"))} " + v("value").let { if (it.isEmpty()) "changes" else "becomes $it" })
            "var.cleared" -> Words("%${cleanName(v("name"))} is cleared")
            "fl.tile" -> Words("you ${mapOf("long" to "hold", "double" to "double-tap")[v("kind")] ?: "tap"} tile ${v("slot")}")
            "fl.command" -> Words("the command ${quoted("command", "").ifEmpty { "you set" }} arrives")
            "fl.flow_active" -> say("${shown("flow", "another flow")} is active"); "fl.task_running" -> say("${shown("task", "a task")} is running")
            else -> {
                // Nothing written for this one: its title, plus whatever was filled in.
                val t = s?.title ?: return Words(if (yes) "a trigger Flowrivo doesn't know fires" else "a trigger Flowrivo doesn't know is off"); val low = if (t.getOrNull(1)?.isUpperCase() == true || t.startsWith("Flowrivo")) t else t.replaceFirstChar { it.lowercaseChar() }
                val a = Explain.args(s.fields, l.args, names, 2).replace(" · ", ", "); Words((if (yes) "" else "not ") + low + if (a.isEmpty()) "" else " ($a)")
            }
        }
    }

    companion object {
        private val IS = Regex("^(it's|you're) "); private val COORDS = Regex("\\s*-?\\d+(\\.\\d+)?\\s*,\\s*-?\\d+(\\.\\d+)?\\s*")
        private val DAYS = listOf("Monday", "Tuesday", "Wednesday", "Thursday", "Friday", "Saturday", "Sunday"); private val MONTHS = listOf("January", "February", "March", "April", "May", "June", "July", "August", "September", "October", "November", "December")
        private fun dayNumbers(raw: String) = raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSortedSet()
        private fun nth(n: Int) = "$n" + if (n % 100 in 11..13) "th" else when (n % 10) { 1 -> "st"; 2 -> "nd"; 3 -> "rd"; else -> "th" }
        private fun metres(raw: String) = raw.toDoubleOrNull()?.let { if (it >= 1000) Maths.format(it / 1000, 1) + " km" else "$raw m" } ?: raw
        fun isPlain(type: String) = type in PLAIN
        /** Triggers with nothing to fill in: how it reads when true, and when not. */
        private val PLAIN = mapOf(
            "time.tick" to "a few seconds pass", "time.date_changed" to "a new day starts", "time.set" to "the clock is changed", "time.zone" to "the time zone changes", "time.alarm_changed" to "your next alarm changes", "time.alarm_ringing" to "an alarm rings", "time.alarm_done" to "an alarm is stopped",
            "place.cell" to "you're near a chosen mobile tower|you're not near a chosen mobile tower",
            "power.idle" to "the phone is in deep sleep|the phone isn't in deep sleep", "power.changed" to "the battery level changes", "power.full" to "the battery is full", "power.hot" to "the battery overheats",
            "net.wifi_changed" to "Wi-Fi connects or disconnects", "net.mobile" to "mobile data is connected|mobile data isn't connected", "net.online" to "the internet works|the internet doesn't work", "net.vpn" to "a VPN is connected|no VPN is connected", "net.ethernet" to "a network cable is connected|no network cable is connected", "net.airplane" to "airplane mode is on|airplane mode is off", "net.autosync" to "auto-sync is on|auto-sync is off", "net.nfc_tag" to "you tap an NFC tag",
            "call.started" to "a call starts", "call.ended" to "a call ends", "call.screened" to "a call is screened", "sms.data" to "a data text arrives", "sms.sent" to "a text has been sent", "sms.failed" to "a text fails to send", "mail.k9" to "an email arrives", "cal.changed" to "your calendar changes",
            "display.on" to "the screen turns on", "display.off" to "the screen turns off", "display.unlocked" to "you unlock the phone", "display.dreaming" to "the screen saver is showing|the screen saver isn't showing", "display.dark" to "dark theme is on|dark theme is off",
            "hw.hdmi" to "an external screen is connected|no external screen is connected", "hw.keyboard" to "a keyboard is attached|no keyboard is attached", "hw.pen" to "the stylus is out|the stylus is in", "hw.media_key" to "a media button is held|no media button is held", "hw.search_long" to "you open the assistant", "hw.fingerprint" to "you swipe the fingerprint reader",
            "sensor.shake" to "you shake the phone", "sensor.near" to "something is close to the screen|nothing is close to the screen", "sensor.magnet" to "a magnet is close|no magnet is close", "sensor.motion" to "you start moving", "sensor.pickup" to "you pick up the phone", "sensor.gesture" to "you draw your gesture", "sensor.asleep" to "you're probably asleep|you're probably awake", "sensor.any" to "a sensor sends a reading",
            "sys.boot" to "the phone starts", "sys.shutdown" to "the phone shuts down", "sys.locale" to "the language changes", "sys.wallpaper" to "the wallpaper changes", "sys.clipboard" to "you copy something", "sys.accessibility" to "an accessibility service is turned on or off", "sys.controls" to "you use a device control", "sys.work" to "the work profile is on|the work profile is off", "sys.shell" to "shell access is ready|shell access isn't ready", "sys.share" to "you share something to Flowrivo",
            "app.start" to "Flowrivo starts watching", "fl.assistant" to "you ask the assistant", "fl.secondary" to "you open the Flowrivo Go icon", "fl.timer" to "a timer finishes", "fl.token" to "the remote address changes", "fl.extra" to "another app fires the extra trigger",
        )
    }
}

/** Renames a variable everywhere it's used, without touching longer names that merely start the same. */
object Refactor {
    fun rename(text: String, from: String, to: String): String {
        val a = cleanName(from)
        return Regex("%" + Regex.escape(a) + "(?![A-Za-z_])").replace(text) { "%" + cleanName(to) }
    }

    fun renameVariable(ws: Workspace, from: String, to: String, actions: (String) -> ActionSpec?, triggers: (String) -> TriggerSpec?, inTask: String? = null): Workspace {
        val a = cleanName(from); val b = cleanName(to)
        fun t(s: String) = rename(s, a, b)
        fun args(m: Map<String, String>, fields: List<Field>) = m.mapValues { (k, v) -> if (fields.firstOrNull { it.key == k }?.type == FieldType.VARIABLE && cleanName(v) == a) b else t(v) }
        fun cond(c: Cond?): Cond? = when (c) { null -> null; is Cond.Test -> c.copy(left = t(c.left), right = t(c.right)); is Cond.Group -> c.copy(items = c.items.map { cond(it)!! }) }
        fun trig(n: TriggerNode): TriggerNode = when (n) { is TriggerNode.Leaf -> n.copy(args = args(n.args, triggers(n.type)?.fields.orEmpty())); is TriggerNode.Group -> n.copy(children = n.children.map(::trig)) }
        fun ui(n: UiNode): UiNode = n.copy(props = n.props.mapValues { (k, v) -> if (k == "var" && cleanName(v) == a) b else t(v) }, events = n.events.mapValues { (_, e) -> e.copy(command = t(e.command), setVar = if (cleanName(e.setVar) == a) b else e.setVar, setValue = t(e.setValue)) }, children = n.children.map(::ui))
        val global = isGlobalName(a)
        return ws.copy(
            tasks = ws.tasks.map { k -> if (!global && inTask != null && k.id != inTask) k else k.copy(params = k.params.map { p -> if (cleanName(p.name) == a) p.copy(name = b) else p }, steps = k.steps.map { s -> s.copy(args = args(s.args, actions(s.type)?.fields.orEmpty()), cond = cond(s.cond)) }) },
            flows = if (global) ws.flows.map { f -> f.copy(trigger = trig(f.trigger) as TriggerNode.Group) } else ws.flows,
            screens = if (global) ws.screens.map { s -> s.copy(root = ui(s.root)) } else ws.screens,
        )
    }
}
