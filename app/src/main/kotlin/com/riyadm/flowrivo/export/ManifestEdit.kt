package com.riyadm.flowrivo.export

/** What the new app's manifest should say. Everything here is decided before packaging starts. */
class AppSpec(
    val id: String, val name: String, val versionCode: Int, val versionName: String,
    /** The permissions to keep. Any other `uses-permission` is removed. */
    val permissions: Set<String>,
    /** Fully qualified activities, services, receivers and providers to remove. */
    val without: Set<String>,
    /** Quick settings tiles that stay, by class name, with the label Android shows in its tile list. */
    val tiles: Map<String, String> = emptyMap(),
    /** Components that ship switched off and the project needs on. */
    val enable: Set<String> = emptySet(),
    /** True when the app opens a full page of its own, which then belongs in the recent apps list. */
    val pageInRecents: Boolean = false,
)

/** Turns Flowrivo's manifest into the exported app's. */
object ManifestEdit {
    private const val LABEL = 0x01010001; private const val NAME = 0x01010003; private const val ENABLED = 0x0101000E; private const val DEBUGGABLE = 0x0101000F; private const val TASK_AFFINITY = 0x01010012; private const val NO_RECENTS = 0x01010017
    private const val VERSION_CODE = 0x0101021B; private const val VERSION_NAME = 0x0101021C; private const val TEST_ONLY = 0x01010272; private const val VERSION_MAJOR = 0x01010576; const val ICON = 0x01010002
    private val PARTS = setOf("activity", "activity-alias", "service", "receiver", "provider")
    private val ID = Regex("[A-Za-z][A-Za-z0-9_]*(\\.[A-Za-z][A-Za-z0-9_]*)+")
    /** Words Java keeps for itself. Android's installer takes them, but some launchers and tools don't. */
    private val RESERVED = setOf("abstract", "assert", "boolean", "break", "byte", "case", "catch", "char", "class", "const", "continue", "default", "do", "double", "else", "enum", "extends", "final", "finally", "float", "for", "goto", "if", "implements", "import", "instanceof", "int", "interface", "long", "native", "new", "package", "private", "protected", "public", "return", "short", "static", "strictfp", "super", "switch", "synchronized", "this", "throw", "throws", "transient", "try", "void", "volatile", "while", "true", "false", "null")

    /** Why [id] can't be a package name, or null when it can. */
    fun problem(id: String): String? = when {
        id.isBlank() -> "Give the app a package name"; id.length > 100 -> "Keep the package name under 100 characters"
        !ID.matches(id) -> "Use at least two parts joined by dots, such as com.example.lights. Each part starts with a letter"
        id.split('.').any { it in RESERVED } -> "\"${id.split('.').first { it in RESERVED }}\" is a reserved word, so pick another"
        id == "android" || id.startsWith("android.") || id.startsWith("com.android.") || id.startsWith("com.google.android.") -> "That name belongs to Android"
        else -> null
    }

    /** The application's own id and the prefix its classes share. The two differ in Flowrivo, by one capital letter. */
    fun ids(doc: Axml): Pair<String, String> { val id = doc.root.plain("package")?.text ?: throw PackException("The app's manifest has no package name"); val app = app(doc).attr(NAME)?.text.orEmpty(); return id to app.substringBeforeLast('.', id) }
    private fun app(doc: Axml) = doc.root.elements.firstOrNull { it.name == "application" } ?: throw PackException("The app's manifest has no application")
    fun icon(doc: Axml): Int = app(doc).attr(ICON)?.takeIf { it.type == Axml.REF }?.data ?: throw PackException("The app has no icon to replace")

    fun rewrite(doc: Axml, s: AppSpec, brand: String = "Flowrivo") {
        val m = doc.root; val (old, space) = ids(doc); problem(s.id)?.let { throw PackException(it) }
        if (m.plain("split") != null || m.attrs.any { it.name == "requiredSplitTypes" || it.name == "isSplitRequired" && it.data != 0 }) throw PackException(SPLIT)
        m.elements.filter { it.name == "uses-permission" || it.name.startsWith("uses-permission-sdk") }.filter { val n = it.attr(NAME)?.text.orEmpty(); n !in s.permissions && !mine(n, old) }.forEach(m.children::remove)

        val a = app(doc)
        a.children.removeAll { it is XmlElement && (it.name in PARTS && it.attr(NAME)?.text in s.without || it.name == "meta-data" && it.attr(NAME)?.text.orEmpty().startsWith("moe.shizuku.")) }
        // An alias can't outlive the activity it points at.
        val left = a.elements.filter { it.name in PARTS }.mapNotNull { it.attr(NAME)?.text }.toSet(); a.children.removeAll { it is XmlElement && it.name == "activity-alias" && it.attr(TARGET)?.text !in left }
        val title = a.attr(LABEL)?.takeIf { it.type == Axml.REF }?.data
        a.put("label", LABEL).set(s.name); a.drop(DEBUGGABLE, TEST_ONLY); m.drop("sharedUserId", "sharedUserLabel", "sharedUserMaxSdkVersion"); m.drop(VERSION_MAJOR)
        a.elements.filter { it.name in PARTS }.forEach { p ->
            val n = p.attr(NAME)?.text.orEmpty(); p.attr(LABEL)?.let { l -> if (l.type == Axml.REF && l.data == title) l.set(s.name) else l.text?.takeIf { it.startsWith("$brand ") }?.let { l.set(s.name + it.removePrefix(brand)) } }
            s.tiles[n]?.let { p.put("label", LABEL).set(it); p.put("enabled", ENABLED).set(true) }; if (n in s.enable) p.put("enabled", ENABLED).set(true)
            p.attr(TASK_AFFINITY)?.let { t -> t.text?.takeIf { it.startsWith("$space.") }?.let { t.set(s.id + it.removePrefix(space)) } }
            if (s.pageInRecents && (n == "$space.screens.ScreenActivity" || n == "$space.screens.PageActivity")) p.drop(NO_RECENTS)
            if (n == "$space.ui.MainActivity") home(p, left)
        }
        // Whatever still carries the old id: provider addresses and the permission that guards the app's own broadcasts.
        m.all().flatMap { it.attrs }.forEach { x -> x.text?.let { t -> if (mine(t, old)) x.set(s.id + t.removePrefix(old)) } }
        m.put("versionCode", VERSION_CODE).set(s.versionCode); m.put("versionName", VERSION_NAME).set(s.versionName)
    }
    private const val TARGET = 0x01010202
    private fun mine(t: String, old: String) = t == old || t.startsWith("$old.")
    /** The gear on Android's App info page opens the exported app's settings. Entries for the share menu go when the page they lead to is gone. */
    private fun home(p: XmlElement, left: Set<String>) {
        fun named(e: String, v: String) = XmlElement(e, line = p.line).apply { put("name", NAME).set(v) }
        if (left.none { it.endsWith(".ui.ShareActivity") }) p.children.removeAll { it is XmlElement && it.name == "meta-data" && it.attr(NAME)?.text == "android.app.shortcuts" }
        p.children += XmlElement("intent-filter", line = p.line).apply { children += named("action", "android.intent.action.APPLICATION_PREFERENCES"); children += named("category", "android.intent.category.DEFAULT") }
    }
    const val SPLIT = "Flowrivo was installed in pieces, the way app stores do it. Exporting needs the full APK. Install the full Flowrivo APK over this one, which keeps your flows, and try again."
}
