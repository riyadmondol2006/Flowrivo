package com.riyadm.flowrivo.export

import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Pack
import kotlinx.serialization.Serializable

/** Travels inside the exported app as assets/app/config.json, next to the project itself. */
@Serializable data class ExportConfig(
    val format: Int = 1, val name: String = "", val id: String = "", val versionCode: Int = 1, val versionName: String = "1.0",
    /** "page", "task:<id>" or "screen:<id>": what tapping the app's icon does. */
    val start: String = "page",
    val notice: String = "",
    /** Names of the [Need]s the app may ask for. */
    val needs: List<String> = emptyList(),
    /** Tasks offered as buttons on the app's own page. */
    val buttons: List<String> = emptyList(),
    /** Settings that travel with the project, such as how often to check the location. */
    val settings: Map<String, String> = emptyMap(),
    /** Differs for every export, so the app can tell an update from a restart. */
    val made: String = "",
)

/** Something the exported app may be allowed to do. [permissions] go in its manifest, [parts] are the components that exist only for it. */
class Grant(val id: String, val label: String, val why: String, val need: Need?, val permissions: Set<String>, val parts: Set<String> = emptySet())

/** Works out from a project what its app needs, so nothing else ends up in there. */
object ExportPlan {
    private const val A = "android.permission."; private const val SPACE = "com.riyadm.flowrivo"
    private fun a(vararg n: String) = n.mapTo(LinkedHashSet()) { A + it }
    private fun parts(vararg n: String) = n.mapTo(LinkedHashSet()) { "$SPACE.$it" }
    private fun of(n: Need, p: Set<String> = emptySet(), c: Set<String> = emptySet()) = Grant(n.name, n.label, n.why, n, p, c)

    val grants: List<Grant> = listOf(
        of(Need.NOTIFICATIONS, a("POST_NOTIFICATIONS", "POST_PROMOTED_NOTIFICATIONS")), of(Need.OVERLAY, a("SYSTEM_ALERT_WINDOW")), of(Need.BATTERY, a("REQUEST_IGNORE_BATTERY_OPTIMIZATIONS")), of(Need.EXACT_ALARMS, a("SCHEDULE_EXACT_ALARM")),
        Grant("INTERNET", "Internet", "Reach websites and devices on your network", null, a("INTERNET", "ACCESS_LOCAL_NETWORK")), Grant("APPS", "Installed apps", "See, close and remove other apps", null, a("QUERY_ALL_PACKAGES", "KILL_BACKGROUND_PROCESSES", "REQUEST_DELETE_PACKAGES")),
        of(Need.LOCATION, a("ACCESS_FINE_LOCATION", "ACCESS_COARSE_LOCATION", "NEARBY_WIFI_DEVICES")), of(Need.BACKGROUND_LOCATION, a("ACCESS_BACKGROUND_LOCATION")), of(Need.BLUETOOTH, a("BLUETOOTH_CONNECT", "BLUETOOTH_SCAN", "BLUETOOTH_ADMIN")),
        of(Need.CAMERA, a("CAMERA")), of(Need.MICROPHONE, a("RECORD_AUDIO", "FOREGROUND_SERVICE_MICROPHONE"), parts("system.RecordService")), of(Need.CONTACTS, a("READ_CONTACTS")), of(Need.CALENDAR, a("READ_CALENDAR", "WRITE_CALENDAR")), of(Need.CALL_LOG, a("READ_CALL_LOG")),
        of(Need.PHONE, a("READ_PHONE_STATE", "CALL_PHONE", "ANSWER_PHONE_CALLS")), of(Need.SMS, a("SEND_SMS", "RECEIVE_SMS", "READ_SMS", "RECEIVE_MMS", "RECEIVE_WAP_PUSH")), of(Need.ACTIVITY, a("ACTIVITY_RECOGNITION")), of(Need.SENSORS, a("BODY_SENSORS")),
        of(Need.MEDIA, a("READ_MEDIA_IMAGES", "READ_MEDIA_VIDEO", "READ_MEDIA_AUDIO", "READ_MEDIA_VISUAL_USER_SELECTED", "READ_EXTERNAL_STORAGE")), of(Need.ALL_FILES, a("MANAGE_EXTERNAL_STORAGE", "READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE")), of(Need.WRITE_SETTINGS, a("WRITE_SETTINGS")),
        of(Need.DND_ACCESS, a("ACCESS_NOTIFICATION_POLICY")), of(Need.USAGE_ACCESS, a("PACKAGE_USAGE_STATS")), of(Need.NOTIFICATION_ACCESS, c = parts("system.NoteListener")), of(Need.ACCESSIBILITY, c = parts("system.Access")), of(Need.DEVICE_ADMIN, c = parts("system.AdminReceiver")),
        of(Need.CALL_SCREENING, c = parts("system.Screening")), of(Need.ASSISTANT, c = parts("system.Assistant", "system.AssistantSessions", "system.AssistantRecognizer", "ui.AssistActivity")), of(Need.KEYBOARD, c = parts("system.Keyboard")), of(Need.VPN, c = parts("system.BlockVpn")),
        of(Need.INSTALL_APPS, a("REQUEST_INSTALL_PACKAGES")), of(Need.SECURE_SETTINGS, a("WRITE_SECURE_SETTINGS", "SET_VOLUME_KEY_LONG_PRESS_LISTENER", "CHANGE_CONFIGURATION")), of(Need.LOGCAT, a("READ_LOGS", "DUMP")), of(Need.DEVICE_OWNER, c = parts("system.AdminReceiver")),
    )
    /** Needs a computer, root or a key of your own, so the app can't simply ask for them. */
    val byHand = setOf(Need.SHELL, Need.ROOT, Need.SECURE_SETTINGS, Need.LOGCAT, Need.DEVICE_OWNER, Need.API_KEY, Need.HEALTH, Need.SMS_APP)

    /** Granted on install and never asked about. Every app gets these, because the engine itself uses them. */
    private val always = a("ACCESS_NETWORK_STATE", "ACCESS_WIFI_STATE", "RECEIVE_BOOT_COMPLETED", "FOREGROUND_SERVICE", "FOREGROUND_SERVICE_SPECIAL_USE", "WAKE_LOCK", "VIBRATE", "MODIFY_AUDIO_SETTINGS", "BLUETOOTH")
    /** Also granted on install, but only kept for the steps and triggers that use them. */
    private val quiet: Map<String, Regex> = mapOf(
        "CHANGE_WIFI_STATE" to "net\\.(wifi|scan|hotspot|info).*", "CHANGE_NETWORK_STATE" to "net\\.(wifi|mobile|hotspot|vpn|usb|bt_tether).*", "NFC" to "net\\.nfc.*", "SET_WALLPAPER" to "disp\\.(wallpaper|colors)", "SET_ALARM" to "sys\\.(alarm|timer).*", "EXPAND_STATUS_BAR" to "disp\\.shade|ui\\..*",
        "READ_SYNC_SETTINGS" to "net\\.(sync|autosync)", "WRITE_SYNC_SETTINGS" to "net\\.(sync|autosync)", "USE_BIOMETRIC" to "ask\\.confirm_identity", "USE_FINGERPRINT" to "ask\\.confirm_identity", "HIGH_SAMPLING_RATE_SENSORS" to "sensor\\..*|sys\\.sensor.*", "BROADCAST_CLOSE_SYSTEM_DIALOGS" to "ui\\..*|phone\\..*", "MODIFY_QUIET_MODE" to "sys\\.work", "CLEAR_APP_CACHE" to "app\\.clear.*", "ACCESS_MOCK_LOCATION" to "loc\\.mock",
    ).entries.associate { (A + it.key) to Regex(it.value) } + mapOf("com.android.alarm.permission.SET_ALARM" to Regex("sys\\.(alarm|timer).*"), "com.termux.permission.RUN_COMMAND" to Regex("code\\.termux"))
    /** Shizuku talks to Flowrivo itself, and only Flowrivo updates itself. */
    private val never = setOf("moe.shizuku.manager.permission.API_V23", "android.permission.UPDATE_PACKAGES_WITHOUT_USER_ACTION")

    /** Doors that let other apps in, or let the person edit. None of them exist in an exported app. */
    val closed = parts("ui.OpenFileActivity", "ui.ShareActivity", "system.PickTaskActivity", "system.ExternalReceiver", "system.TaskNames", "system.UpdateReceiver") + "rikka.shizuku.ShizukuProvider"
    private val widget = parts("system.FlowWidgetReceiver", "system.WidgetPinned", "ui.WidgetSetupActivity"); private val dream = parts("system.ScreenDream"); private val controls = parts("system.ControlsHost"); private val nfc = parts("ui.NfcActivity", "NfcAny"); private val second = parts("Go", "ui.GoActivity"); private val phrase = parts("system.PhraseActivity")
    /** Opens when a tile is held, so it's there for as long as there are tiles. */
    private val held = parts("system.TileHeldActivity")
    fun tile(slot: Int) = "$SPACE.system.Tile$slot"
    private const val SLOTS = com.riyadm.flowrivo.system.SlotTile.SLOTS

    /** Variables that only work with a permission, though no step mentions it. */
    private val readers: List<Pair<Regex, Need>> = listOf("SSID|WIFII|LOC|LOCACC|LOCALT|LOCSPD|LOCTMS|CELLID|CELLSIG|CELLSRV" to Need.LOCATION, "MTRACK|MARTIST|MALBUM|MAPP|NTITLE" to Need.NOTIFICATION_ACCESS, "APP|APPNAME|LAPP" to Need.USAGE_ACCESS, "SMSR[A-Z]" to Need.SMS, "CO?(NUM|NAME|DATE|TIME|DUR)" to Need.CALL_LOG, "CO?NAME|SMSRN" to Need.CONTACTS, "CELLSRV" to Need.PHONE, "CALS|CALTITLE|CALDESCR|CALLOC" to Need.CALENDAR, "HEART" to Need.SENSORS, "WIN" to Need.ACCESSIBILITY, "STEPS" to Need.ACTIVITY).map { (k, v) -> Regex(k) to v }
    private val online = Regex("net\\.(request|auth|http|mqtt|wake|socket|ping|reply)|home\\.(mqtt|assistant)|ai\\..*|code\\..*|ask\\.html|loc\\.(map|pick)|scr\\.(web|map|video)")
    private val others = Regex("app\\.(?!start).*|plugin\\..*|fl\\.plugin|sys\\.default_app|net\\.(firewall|usage)|phone\\.via_app|note\\..*|code\\..*")
    private val link = Regex("(https?|wss?|mqtts?|rtsp)://", RegexOption.IGNORE_CASE); private val variable = Regex("%([A-Z][A-Z0-9_]*)\\b")

    /** What a project uses. [grants] maps each permission group to the tasks and flows that want it. */
    class Use(val ids: Set<String>, val grants: Map<String, List<String>>, val shell: List<String>, val pack: Pack) {
        val scripts get() = ids.any { it.startsWith("code.") || it == "fl.plugin" || it.startsWith("plugin.") } || pack.screens.any { s -> s.root.walk().any { it.props["actions"] == "true" } }
    }

    fun read(p: Pack, actions: (String) -> ActionSpec?, triggers: (String) -> TriggerSpec?): Use {
        val ids = LinkedHashSet<String>(); val g = LinkedHashMap<String, LinkedHashSet<String>>(); val shell = LinkedHashSet<String>()
        fun want(id: String, who: String) { g.getOrPut(id) { LinkedHashSet() } += who }
        fun texts(who: String, l: Iterable<String>) = l.forEach { t -> if (link.containsMatchIn(t)) want("INTERNET", who); variable.findAll(t).forEach { m -> readers.forEach { (r, n) -> if (r.matches(m.groupValues[1])) want(n.name, who) } } }
        fun item(id: String, needs: Set<Need>, who: String) { ids += id; needs.forEach { n -> if (n == Need.SHELL || n == Need.ROOT) shell += who; want(n.name, who) }; if (online.matches(id)) want("INTERNET", who); if (others.matches(id)) want("APPS", who) }
        fun cond(c: Cond?): List<String> = when (c) { null -> emptyList(); is Cond.Test -> listOf(c.left, c.right); is Cond.Group -> c.items.flatMap(::cond) }
        p.tasks.forEach { t -> t.steps.filter { it.enabled }.forEach { s -> val d = actions(s.type); item(s.type, d?.needs.orEmpty(), t.name); if (s.type == "wid.timer") { /* Flowrivo has these two anyway. An app of its own has to ask. */ want("EXACT_ALARMS", t.name); if (s.args["show"] != "false") want("NOTIFICATIONS", t.name) }; texts(t.name, s.args.values + cond(s.cond)); d?.fields.orEmpty().forEach { f -> if (f.type == FieldType.APP && !s.args[f.key].isNullOrBlank()) want("APPS", t.name) } } }
        p.flows.forEach { f -> f.trigger.leaves().forEach { l -> item(l.type, triggers(l.type)?.needs.orEmpty(), f.name); texts(f.name, l.args.values) } }
        p.screens.forEach { s -> s.root.walk().forEach { n -> texts(s.name, n.props.values + n.events.values.map { it.setValue }); if (n.type in setOf("web", "map", "video")) want("INTERNET", s.name) } }
        if (p.flows.isNotEmpty()) { want("NOTIFICATIONS", "Running in the background"); want("BATTERY", "Running in the background") }
        // The two-step location permission can't be asked for on its own.
        g["BACKGROUND_LOCATION"]?.let { w -> w.forEach { want("LOCATION", it) } }
        return Use(ids, g.mapValues { it.value.toList() }, shell.toList(), p)
    }

    /** Permissions this version of Flowrivo has that no group above knows about. They are kept, and the page names them. */
    fun unknown(template: Set<String>): Set<String> { val known = grants.flatMapTo(HashSet()) { it.permissions } + always + quiet.keys + never; return template.filterTo(LinkedHashSet()) { it !in known } }

    /** Turns the person's choices into a manifest. [allowed] holds the ids of the grants to include, [template] the permissions this version has. */
    fun spec(u: Use, c: ExportConfig, allowed: Set<String>, template: Set<String>): AppSpec {
        val on = grants.filter { it.id in allowed }; val p = u.pack
        val used = (p.tiles.map { it.slot } + p.flows.flatMap { f -> f.trigger.leaves().filter { it.type == "fl.tile" } }.mapNotNull { (it.args["slot"] ?: "1").toIntOrNull() } + p.tasks.flatMap { it.steps }.filter { it.enabled && it.type == "fl.tile" }.mapNotNull { (it.args["slot"] ?: "1").toIntOrNull() }).filter { it in 1..SLOTS }.toSet()
        // A step that offers a tile, or takes its number from a variable, may mean any of them, so they all have to exist.
        val all = "fl.tile_ask" in u.ids || p.tasks.any { t -> t.steps.any { it.enabled && it.type == "fl.tile" && '%' in it.args["slot"].orEmpty() } }
        val keep = on.flatMapTo(HashSet()) { it.parts }
        if (p.screens.any { it.mode == ScreenMode.WIDGET } || "wid.update" in u.ids) keep += widget; if (p.screens.any { it.mode == ScreenMode.DREAM }) keep += dream; if ("home.control" in u.ids || "sys.controls" in u.ids) keep += controls; if ("net.nfc_tag" in u.ids) keep += nfc; if ("fl.secondary" in u.ids) keep += second; if ("fl.assistant" in u.ids) keep += phrase; if (all || used.isNotEmpty()) keep += held
        val optional = grants.flatMapTo(HashSet()) { it.parts } + widget + dream + controls + nfc + second + phrase + held + (if (all) emptyList() else (1..SLOTS).filter { it !in used }.map(::tile))
        val scripted = u.ids.any { it.startsWith("code.") }
        return AppSpec(c.id, c.name, c.versionCode, c.versionName, always + unknown(template) + on.flatMap { it.permissions } + quiet.filter { (_, r) -> scripted || u.ids.any(r::matches) }.keys - never, optional - keep + closed,
            used.associate { s -> tile(s) to (p.tiles.firstOrNull { it.slot == s }?.label?.ifBlank { null } ?: if (used.size == 1) c.name else "${c.name} $s") }, if ("fl.secondary" in u.ids) setOf("$SPACE.Go") else emptySet(),
            c.start.startsWith("screen:") && p.screens.any { it.id == c.start.substringAfter(':') && it.mode == ScreenMode.FULLSCREEN })
    }

    /** Things that worked in Flowrivo and won't in the exported app. */
    fun warnings(u: Use): List<String> = buildList {
        if (u.shell.isNotEmpty()) add("Shizuku only works with Flowrivo itself. In an exported app these need a rooted phone: ${u.shell.take(5).joinToString()}")
        if ("sys.share" in u.ids) add("Exported apps aren't in the share menu, so the \"Shared to Flowrivo\" trigger won't fire")
        if ("fl.import" in u.ids || "ai.make_task" in u.ids || "fl.edit" in u.ids || "scr.edit" in u.ids || "fl.token" in u.ids) add("Steps that import, edit or open the browser editor do nothing in an exported app, because it has no editor")
        if (u.scripts) add("This project runs scripts or plugins, and their permissions can't be worked out. Check the list yourself")
        if (u.ids.any { it.startsWith("ai.") }) add("Your API key stays on this phone. People who use the app add their own")
        val inside = u.pack.flows.flatMap { listOf(it.id, it.name.lowercase()) }.toSet(); val gone = u.pack.tasks.flatMap { t -> t.steps.filter { it.enabled && it.type in setOf("fl.flow") }.mapNotNull { it.args["flow"] } }.filter { it.isNotBlank() && '%' !in it && it.lowercase() !in inside && it !in inside }.distinct()
        if (gone.isNotEmpty()) add("${gone.size} ${if (gone.size == 1) "step switches a flow" else "steps switch flows"} that ${if (gone.size == 1) "isn't" else "aren't"} part of this export")
    }

    /** Global variables a project reads or writes, whether as %Name or as the name in a variable field. */
    fun variables(p: Pack, actions: (String) -> ActionSpec?): Set<String> {
        val out = HashSet<String>(); fun text(t: String) = Regex("%+([A-Za-z][A-Za-z0-9_]*)").findAll(t).forEach { out += it.groupValues[1] }
        fun cond(c: Cond?) { when (c) { null -> {}; is Cond.Test -> { text(c.left); text(c.right) }; is Cond.Group -> c.items.forEach(::cond) } }
        p.tasks.forEach { t -> t.steps.forEach { s -> s.args.values.forEach(::text); cond(s.cond); actions(s.type)?.fields.orEmpty().filter { it.type == FieldType.VARIABLE }.forEach { f -> s.args[f.key]?.let { out += cleanName(it) } } } }
        p.flows.forEach { f -> f.trigger.leaves().forEach { l -> l.args.values.forEach(::text); if (l.type.startsWith("var.")) l.args.values.forEach { out += cleanName(it) } } }
        p.screens.forEach { s -> s.root.walk().forEach { n -> n.props.values.forEach(::text); n.props["var"]?.let { out += cleanName(it) }; n.events.values.forEach { e -> text(e.setValue); out += cleanName(e.setVar) } } }
        return out.filterTo(LinkedHashSet()) { it.isNotEmpty() && isGlobalName(it) }
    }

    /** Tasks nothing else starts. Those are the ones a person would want a button for. */
    fun buttons(p: Pack, actions: (String) -> ActionSpec?): List<String> {
        val used = HashSet<String?>(); p.flows.forEach { used += it.enterTaskId; used += it.exitTaskId }; p.tiles.forEach { used += it.taskId; used += it.longTaskId; used += it.doubleTaskId }; p.screens.forEach { s -> s.root.walk().forEach { n -> n.events.values.forEach { used += it.taskId } } }
        p.tasks.forEach { t -> used += t.errorTaskId; t.steps.forEach { s -> used += s.onError.taskId; if (s.type.startsWith(TaskRunner.CUSTOM_PREFIX)) used += s.type.removePrefix(TaskRunner.CUSTOM_PREFIX); actions(s.type)?.fields.orEmpty().filter { it.type == FieldType.TASK }.forEach { f -> s.args[f.key]?.let { r -> used += p.tasks.firstOrNull { it.id == r || it.name.equals(r, true) }?.id } } } }
        return p.tasks.filter { it.id !in used && it.steps.isNotEmpty() }.sortedBy { it.order }.map { it.id }
    }

    /** An update brings the author's new version and leaves the person's own switches the way they set them. */
    fun merge(old: Workspace?, p: Pack): Workspace { val was = old?.flows.orEmpty().associateBy { it.id }; return Workspace(flows = p.flows.map { f -> was[f.id]?.let { f.copy(enabled = it.enabled) } ?: f }, tasks = p.tasks, screens = p.screens, tiles = p.tiles) }
}
