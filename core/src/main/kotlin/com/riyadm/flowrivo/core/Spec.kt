package com.riyadm.flowrivo.core

enum class FieldType {
    TEXT, LONG_TEXT, CODE, NUMBER, SLIDER, SWITCH, CHOICE, APP, FILE, FOLDER, TASK, FLOW, SCREEN, COLOR, ICON,
    CONTACT, PLACE, VARIABLE, TIME, DATE, SOUND, IMAGE, WIFI, BLUETOOTH, CALENDAR, DAYS, NFC, PLUGIN
}

data class Choice(val id: String, val label: String)

data class Field(
    val key: String,
    val label: String,
    val type: FieldType = FieldType.TEXT,
    val default: String = "",
    val required: Boolean = false,
    val choices: List<Choice> = emptyList(),
    val min: Int = 0,
    val max: Int = 100,
    val unit: String = "",
    val hint: String = "",
    /** Argument position in imported Tasker data, or -1. */
    val legacy: Int = -1,
    /** Tucked under "More options" in the form. */
    val advanced: Boolean = false,
    /** Shown only while another field has one of these values. */
    val showIf: Pair<String, Set<String>>? = null,
)

data class Output(val name: String, val label: String, val list: Boolean = false)

enum class Category(val label: String) {
    LOGIC("Logic & timing"), VARIABLES("Variables & text"), ALERT("Notify & speak"), INPUT("Ask & dialogs"),
    APP("Apps"), SCREENS("Screens & widgets"), AUDIO("Volume & sound"), MEDIA("Media & camera"), DISPLAY("Display"),
    NET("Network & web"), PHONE("Calls & messages"), CALENDAR("Calendar"), LOCATION("Location"), FILE("Files"),
    IMAGE("Images"), CONTROL("Touch & keys"), SYSTEM("System"), SETTINGS("Open settings"), CODE("Code & shell"),
    AI("AI"), CRYPTO("Encryption"), HOME("Smart home"), FLOWRIVO("Flowrivo"), PLUGIN("Plugins"), MINE("My actions"),
}

/** What must be in place before an action or trigger can work. The app maps each to a check and a fix. */
enum class Need(val label: String, val why: String) {
    NOTIFICATIONS("Notifications", "Show notifications"),
    OVERLAY("Display over other apps", "Show dialogs and open apps from the background"),
    WRITE_SETTINGS("Modify system settings", "Change brightness, timeout and rotation"),
    SECURE_SETTINGS("Secure settings access", "Change protected settings. Granted once from a computer or through Shizuku"),
    SHELL("Shizuku, ADB or root", "Android reserves this switch for system apps, so it goes through a shell"),
    ROOT("Root", "Only works on a rooted phone"),
    ACCESSIBILITY("Accessibility service", "Press keys, read the screen and see which app is open"),
    NOTIFICATION_ACCESS("Notification access", "Read and dismiss notifications"),
    USAGE_ACCESS("Usage access", "See which app is in use"),
    DND_ACCESS("Do Not Disturb access", "Change Do Not Disturb and silent mode"),
    DEVICE_ADMIN("Device admin", "Lock the screen and watch unlock attempts"),
    DEVICE_OWNER("Device owner", "Only for phones set up with Flowrivo as owner"),
    EXACT_ALARMS("Alarms & reminders", "Run at the exact minute"),
    ALL_FILES("All files access", "Read and write any folder"),
    BATTERY("Unrestricted battery", "Stay running in the background"),
    LOCATION("Location", "Find where you are and name Wi-Fi networks"),
    BACKGROUND_LOCATION("Location all the time", "Notice places while the app is closed"),
    BLUETOOTH("Nearby devices", "See Bluetooth devices"),
    CAMERA("Camera", "Take photos and use the torch"),
    MICROPHONE("Microphone", "Record audio and hear you"),
    CONTACTS("Contacts", "Look up names and numbers"),
    CALENDAR("Calendar", "Read and edit events"),
    CALL_LOG("Call history", "Read recent calls"),
    PHONE("Phone", "Make calls and see call state"),
    SMS("SMS", "Send and read texts"),
    ACTIVITY("Physical activity", "Count steps"),
    SENSORS("Body sensors", "Read heart rate"),
    HEALTH("Health Connect", "Read and write health data"),
    INSTALL_APPS("Install apps", "Install APK files"),
    CALL_SCREENING("Call screening role", "Decide what happens to incoming calls"),
    ASSISTANT("Default assistant", "Respond to the assistant gesture"),
    KEYBOARD("Flowrivo keyboard", "Type into other apps"),
    SMS_APP("Default SMS app", "Store and manage messages"),
    LOGCAT("System log access", "Watch the system log. Granted from a computer or Shizuku"),
    VPN("VPN permission", "Block network access per app"),
    API_KEY("Your own API key", "Uses a service account that you provide"),
    MEDIA("Photos and media", "Find and save pictures"),
}

data class ActionSpec(
    val id: String,
    val title: String,
    val category: Category,
    val summary: String,
    val fields: List<Field> = emptyList(),
    val outputs: List<Output> = emptyList(),
    val needs: Set<Need> = emptySet(),
    /** Tasker action codes this covers, so imports land here. */
    val codes: List<Int> = emptyList(),
    val minSdk: Int = 0,
    val keywords: String = "",
    /** Pure steps still run during a dry run. */
    val pure: Boolean = false,
    /** Shown to the user when Android limits what this can do. */
    val note: String = "",
) {
    fun field(key: String) = fields.firstOrNull { it.key == key }
}

class ActionDef(val spec: ActionSpec, val run: suspend StepScope.() -> Unit)

enum class TriggerKind { STATE, EVENT }

data class TriggerSpec(
    val id: String,
    val title: String,
    val category: TriggerCategory,
    val kind: TriggerKind,
    val summary: String,
    val fields: List<Field> = emptyList(),
    val outputs: List<Output> = emptyList(),
    val needs: Set<Need> = emptySet(),
    val codes: List<Int> = emptyList(),
    val minSdk: Int = 0,
    val keywords: String = "",
    val note: String = "",
)

enum class TriggerCategory(val label: String) {
    TIME("Time"), PLACE("Place"), APP("Apps"), NOTIFY("Notifications"), POWER("Power & battery"),
    NET("Connections"), PHONE("Calls & messages"), DISPLAY("Display"), HARDWARE("Buttons & hardware"),
    SENSOR("Sensors"), MEDIA("Media"), CALENDAR("Calendar"), FILE("Files & storage"), SYSTEM("System"),
    VARIABLE("Variables"), FLOWRIVO("Flowrivo"), HOME("Smart home"), PLUGIN("Plugins"),
}

/** Form builder shared by actions and triggers. */
class Fields {
    internal val fields = ArrayList<Field>()
    internal val outputs = ArrayList<Output>()

    fun add(f: Field) { fields += f }
    fun text(key: String, label: String, default: String = "", required: Boolean = false, hint: String = "", legacy: Int = -1, advanced: Boolean = false, type: FieldType = FieldType.TEXT, showIf: Pair<String, Set<String>>? = null) =
        add(Field(key, label, type, default, required, hint = hint, legacy = legacy, advanced = advanced, showIf = showIf))
    fun long(key: String, label: String, default: String = "", required: Boolean = false, hint: String = "", legacy: Int = -1, advanced: Boolean = false, showIf: Pair<String, Set<String>>? = null) =
        text(key, label, default, required, hint, legacy, advanced, FieldType.LONG_TEXT, showIf)
    fun code(key: String, label: String, default: String = "", required: Boolean = true, hint: String = "", legacy: Int = -1) =
        text(key, label, default, required, hint, legacy, false, FieldType.CODE)
    fun number(key: String, label: String, default: Int? = null, min: Int = 0, max: Int = Int.MAX_VALUE, unit: String = "", required: Boolean = false, legacy: Int = -1, advanced: Boolean = false, hint: String = "", showIf: Pair<String, Set<String>>? = null) =
        add(Field(key, label, FieldType.NUMBER, default?.toString().orEmpty(), required, min = min, max = max, unit = unit, legacy = legacy, advanced = advanced, hint = hint, showIf = showIf))
    fun slider(key: String, label: String, default: Int, min: Int, max: Int, unit: String = "", legacy: Int = -1, advanced: Boolean = false, showIf: Pair<String, Set<String>>? = null) =
        add(Field(key, label, FieldType.SLIDER, default.toString(), min = min, max = max, unit = unit, legacy = legacy, advanced = advanced, showIf = showIf))
    fun switch(key: String, label: String, default: Boolean = false, legacy: Int = -1, advanced: Boolean = false, hint: String = "", showIf: Pair<String, Set<String>>? = null) =
        add(Field(key, label, FieldType.SWITCH, default.toString(), legacy = legacy, advanced = advanced, hint = hint, showIf = showIf))
    fun choice(key: String, label: String, vararg options: Pair<String, String>, default: String? = null, legacy: Int = -1, advanced: Boolean = false, showIf: Pair<String, Set<String>>? = null) =
        add(Field(key, label, FieldType.CHOICE, default ?: options.first().first, choices = options.map { Choice(it.first, it.second) }, legacy = legacy, advanced = advanced, showIf = showIf))
    /** Off / On / Toggle, in the order Tasker stores them. */
    fun toggle(key: String = "set", label: String = "Set to", legacy: Int = 0) =
        choice(key, label, "off" to "Off", "on" to "On", "toggle" to "Toggle", default = "on", legacy = legacy)
    fun app(key: String = "app", label: String = "App", required: Boolean = true, legacy: Int = -1, hint: String = "") = text(key, label, "", required, hint, legacy, type = FieldType.APP)
    fun file(key: String = "file", label: String = "File", required: Boolean = true, legacy: Int = -1, hint: String = "", showIf: Pair<String, Set<String>>? = null) = text(key, label, "", required, hint, legacy, type = FieldType.FILE, showIf = showIf)
    fun folder(key: String = "folder", label: String = "Folder", required: Boolean = true, legacy: Int = -1, hint: String = "") = text(key, label, "", required, hint, legacy, type = FieldType.FOLDER)
    fun variable(key: String = "var", label: String = "Save result in", default: String = "", required: Boolean = false, legacy: Int = -1, advanced: Boolean = false) = text(key, label, default, required, "", legacy, advanced, FieldType.VARIABLE)
    fun task(key: String = "task", label: String = "Task", required: Boolean = true, legacy: Int = -1, advanced: Boolean = false, showIf: Pair<String, Set<String>>? = null) = text(key, label, "", required, "", legacy, advanced, FieldType.TASK, showIf)
    fun color(key: String, label: String, default: String = "", legacy: Int = -1, advanced: Boolean = false) = text(key, label, default, false, "", legacy, advanced, FieldType.COLOR)
    fun icon(key: String = "icon", label: String = "Icon", legacy: Int = -1, advanced: Boolean = false) = text(key, label, "", false, "", legacy, advanced, FieldType.ICON)
    fun out(name: String, label: String, list: Boolean = false) { outputs += Output(name, label, list) }
}

interface ActionRegistry {
    val all: Collection<ActionDef>
    fun find(id: String): ActionDef?
    fun byCode(code: Int): ActionDef? = all.firstOrNull { code in it.spec.codes }
}

open class MapRegistry(defs: Iterable<ActionDef>) : ActionRegistry {
    private val map = LinkedHashMap<String, ActionDef>().apply {
        defs.forEach { d -> require(put(d.spec.id, d) == null) { "Duplicate action id ${d.spec.id}" } }
    }
    private val codes = HashMap<Int, ActionDef>().apply {
        map.values.forEach { d -> d.spec.codes.forEach { c -> require(put(c, d) == null) { "Code $c is claimed twice (${d.spec.id})" } } }
    }
    override val all get() = map.values
    override fun find(id: String) = map[id]
    override fun byCode(code: Int) = codes[code]
}

/** Collects definitions for one category. */
class ActionPack(private val category: Category) {
    val defs = ArrayList<ActionDef>()
    fun action(
        id: String, title: String, summary: String, vararg codes: Int,
        needs: Set<Need> = emptySet(), minSdk: Int = 0, keywords: String = "", pure: Boolean = false, note: String = "",
        category: Category = this.category, form: Fields.() -> Unit = {}, run: suspend StepScope.() -> Unit,
    ) {
        val f = Fields().apply(form)
        defs += ActionDef(ActionSpec(id, title, category, summary, f.fields, f.outputs, needs, codes.toList(), minSdk, keywords, pure, note), run)
    }
}

fun actions(category: Category, build: ActionPack.() -> Unit): List<ActionDef> = ActionPack(category).apply(build).defs

/** Runs a form block and returns its fields and outputs. */
fun formOf(form: Fields.() -> Unit): Pair<List<Field>, List<Output>> = Fields().apply(form).let { it.fields to it.outputs }
