package com.riyadm.flowrivo.export

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.util.Base64
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.Pack
import com.riyadm.flowrivo.ui.IconArt
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.MapSerializer
import kotlinx.serialization.builtins.serializer
import java.io.ByteArrayOutputStream
import java.io.File

/** The export page's other half: gathers the project, draws the icon, keeps the signing key and runs the [Packager]. */
object Exporter {
    /** What the person chose for one project, task or screen. Kept, so the next export is an update of the same app. */
    @Serializable data class Setup(
        val name: String, val id: String, val versionCode: Int = 1, val versionName: String = "1.0", val icon: String = "bolt", val color: String = "#00796B", val start: String = "page",
        /** "same", "on" or "off": how the flows start out. */ val flows: String = "same", val notice: String = "", /** Copy variables and server addresses into the app. */ val values: Boolean = false,
        /** Permission groups added to, or left out of, what the project was found to need. */ val add: Set<String> = emptySet(), val leave: Set<String> = emptySet(), val madeAt: Long = 0,
    )
    sealed interface State { data object Idle : State; data class Busy(val part: Float) : State; data class Done(val file: File, val setup: Setup) : State; data class Failed(val text: String) : State }
    /** Lives here rather than in the page, so leaving the page doesn't stop an export. */
    val state = MutableStateFlow<State>(State.Idle)

    private fun dir(h: Hub) = File(h.app.filesDir, "exports").apply { mkdirs() }
    private val setups = MapSerializer(String.serializer(), Setup.serializer())
    /** Names, versions and icons of what was exported. It sits next to the big files, not among them, because those are left out of Android's backup. */
    private fun book(h: Hub) = File(h.app.filesDir, "export-setups.json")
    private fun load(h: Hub): Map<String, Setup> = listOf(book(h), File(dir(h), "setups.json")).firstOrNull { it.exists() }?.let { f -> runCatching { FlowrivoJson.decodeFromString(setups, f.readText()) }.getOrNull() }.orEmpty()
    @Synchronized fun remember(h: Hub, ref: String, s: Setup) {
        val all = load(h) + (ref to s); book(h).writeText(FlowrivoJson.encodeToString(setups, all))
        // Icon pictures nobody uses any more. New ones get a minute's grace, since they are copied before they are chosen.
        val used = all.values.map { it.icon }.toSet(); dir(h).listFiles().orEmpty().filter { it.name.startsWith("icon-") && it.path !in used && System.currentTimeMillis() - it.lastModified() > 60_000 }.forEach { it.delete() }
    }

    /** Items are written as "project.home", "task.1a2b" or "screen.3c4d". */
    fun setup(h: Hub, ref: String): Setup? { val w = h.store.now; val id = ref.substringAfter('.')
        load(h)[ref]?.let { return it }
        val (name, icon) = when (ref.substringBefore('.')) { "project" -> w.projects.firstOrNull { it.id == id }?.let { it.name to it.icon }; "task" -> w.task(id)?.let { it.name to it.icon }; else -> w.screens.firstOrNull { it.id == id }?.let { it.name to "widgets" } } ?: return null
        // Two exports sharing a package name would replace each other on the phone.
        val taken = load(h).values.map { it.id }.toSet(); val base = "my.flows.${slug(name)}"; val free = generateSequence(1) { it + 1 }.map { if (it == 1) base else "$base$it" }.first { it !in taken }
        return Setup(name, free, icon = icon.takeIf { it in IconArt.all } ?: "bolt", start = when (ref.substringBefore('.')) { "task" -> "task:$id"; "screen" -> "screen:$id"; else -> "page" }, notice = "$name is running")
    }
    fun slug(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "").take(30).let { if (it.isEmpty() || it[0].isDigit()) "app$it" else it }.let { if (ManifestEdit.problem("a.$it") != null) "app$it" else it }

    /** The item with everything it leans on: other tasks, screens, tiles, and the task that runs after an error. */
    fun gather(h: Hub, ref: String): Pack? { val w = h.store.now; val id = ref.substringAfter('.')
        val flows = if (ref.startsWith("project.")) w.flows.filter { it.projectId == id } else emptyList(); val screens = if (ref.startsWith("project.")) w.screens.filter { it.projectId == id } else w.screens.filter { ref.startsWith("screen.") && it.id == id }
        var tasks = if (ref.startsWith("project.")) w.tasks.filter { it.projectId == id } else w.tasks.filter { ref.startsWith("task.") && it.id == id }; if (flows.isEmpty() && screens.isEmpty() && tasks.isEmpty()) return null
        var p: Pack; while (true) { p = h.backups.export(flows, tasks, screens); val have = p.tasks.map { it.id }.toSet(); val more = p.tasks.mapNotNull { w.task(it.errorTaskId) }.filter { it.id !in have }.distinct(); if (more.isEmpty()) break; tasks = tasks + more }
        val have = p.tasks.map { it.id }.toSet(); return p.copy(tiles = w.tiles.filter { t -> listOf(t.taskId, t.longTaskId, t.doubleTaskId).any { it in have } })
    }
    fun use(h: Hub, p: Pack) = ExportPlan.read(p, { h.actions.find(it)?.spec }, { h.triggers.find(it)?.spec })
    /** Global variables the project mentions, with what they hold now. */
    fun values(h: Hub, p: Pack): Map<String, String> { val named = ExportPlan.variables(p) { h.actions.find(it)?.spec }; return h.globals.snapshot().filterKeys { it in named || it.trimEnd(Char::isDigit) in named } }
    @Suppress("DEPRECATION") fun permissions(c: Context): Set<String> = c.packageManager.getPackageInfo(c.packageName, PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty().toSet()
    fun allowed(u: ExportPlan.Use, s: Setup) = u.grants.keys - s.leave + s.add
    /** Set when this copy of Flowrivo can't serve as the template. */
    fun obstacle(c: Context): String? = if (!c.applicationInfo.splitSourceDirs.isNullOrEmpty()) ManifestEdit.SPLIT else null

    // --- the key ---
    fun hasKey(h: Hub) = h.vault.has("export.key")
    fun key(h: Hub): SigningKey? { val k = h.vault.get("export.key") ?: return null; val c = h.vault.get("export.cert") ?: return null; return runCatching { SigningKey.of(Base64.decode(k, Base64.NO_WRAP), Base64.decode(c, Base64.NO_WRAP)) }.getOrNull() }
    fun keep(h: Hub, k: SigningKey) { h.vault.put("export.key", Base64.encodeToString(k.key.encoded, Base64.NO_WRAP)); h.vault.put("export.cert", Base64.encodeToString(k.cert.encoded, Base64.NO_WRAP)) }
    /** Never makes a new key while an unreadable one exists: every app signed with the old key would silently lose its updates. */
    @Synchronized fun keyOrNew(h: Hub): SigningKey = key(h) ?: if (hasKey(h)) throw PackException("Your signing key can't be read on this phone, which happens after moving to a new one. Choose \"Use another key\" and open the copy you saved") else SigningKey.make().also { keep(h, it) }
    fun forgetKey(h: Hub) { h.vault.put("export.key", null); h.vault.put("export.cert", null) }

    // --- the icon ---
    private fun dark(c: Int) = !IconArt.isLight(c)
    fun back(s: Setup) = IconArt.color(s.color) ?: 0xFF00796B.toInt()
    fun ink(s: Setup) = if (dark(back(s))) Color.WHITE else 0xFF17201C.toInt()
    fun art(c: Context, s: Setup): IconArtwork {
        val glyph = s.icon in IconArt.all; val v = IconArt.vector(if (glyph) s.icon else "bolt"); val p = VectorArt.paths(v); val w = v.viewportWidth
        fun layer(col: Int) = VectorArt.drawable(108, 108f, p, col, w, 46f)
        val status = VectorArt.drawable(24, w, p, Color.WHITE)
        if (glyph) return IconArtwork(layer(ink(s)), VectorArt.fill(back(s)), layer(Color.BLACK), status)
        val b = runCatching { IconArt.picture(c, s.icon, 432) }.getOrNull() ?: throw PackException("The icon picture couldn't be read. Choose it again")
        // Launchers show the middle 72 of 108 dp. A little extra keeps the edge from showing at the mask.
        val o = Bitmap.createBitmap(432, 432, Bitmap.Config.ARGB_8888); val n = minOf(b.width, b.height); val at = (432 - 296) / 2; Canvas(o).drawBitmap(b, Rect((b.width - n) / 2, (b.height - n) / 2, (b.width + n) / 2, (b.height + n) / 2), Rect(at, at, at + 296, at + 296), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
        return IconArtwork(ByteArrayOutputStream().also { o.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray(), VectorArt.fill(back(s)), null, status)
    }

    // --- making it ---
    fun start(h: Hub, ref: String, s: Setup) {
        if (state.value is State.Busy) return; state.value = State.Busy(0f); remember(h, ref, s)
        h.scope.launch(Dispatchers.IO) {
            try { val f = build(h, ref, s) { state.value = State.Busy(it) }; val next = s.copy(versionCode = s.versionCode + 1, madeAt = System.currentTimeMillis()); remember(h, ref, next); state.value = State.Done(f, s) }
            catch (e: PackException) { state.value = State.Failed(e.message.orEmpty()) } catch (e: Exception) { android.util.Log.e("Flowrivo", "export", e); state.value = State.Failed("The export stopped: ${e.message ?: e.javaClass.simpleName}") } catch (e: OutOfMemoryError) { state.value = State.Failed("The phone ran out of memory. Close other apps and try again") }
        }
    }
    private fun build(h: Hub, ref: String, s: Setup, progress: (Float) -> Unit): File {
        val c = h.app; obstacle(c)?.let { throw PackException(it) }; ManifestEdit.problem(s.id)?.let { throw PackException(it) }; if (s.id == c.packageName) throw PackException("That is Flowrivo's own package name. Pick another"); if (s.name.isBlank()) throw PackException("Give the app a name")
        val raw = gather(h, ref) ?: throw PackException("There is nothing in here to export yet"); val u = use(h, raw); val allowed = allowed(u, s)
        val pack = raw.copy(title = s.name, variables = if (s.values) values(h, raw) else emptyMap(), flows = raw.flows.map { f -> f.copy(needsReview = false, enabled = when (s.flows) { "on" -> f.trigger.leaves().isNotEmpty(); "off" -> false; else -> f.enabled }) })
        val cfg = ExportConfig(name = s.name.trim(), id = s.id, versionCode = s.versionCode, versionName = s.versionName.trim().ifBlank { "1.0" }, start = s.start.takeIf { v -> pack.tasks.any { "task:${it.id}" == v } || pack.screens.any { "screen:${it.id}" == v } } ?: "page", notice = s.notice.trim(), needs = Need.entries.filter { it.name in allowed || it in ExportPlan.byHand && it.name in u.grants && it.name !in s.leave }.map { it.name }, buttons = ExportPlan.buttons(pack) { h.actions.find(it)?.spec }, settings = settings(h, s.values), made = newId())
        val out = File(dir(h), "${s.name.replace(Regex("[^\\p{L}\\p{N} _-]"), "").trim().ifBlank { "app" }.replace(' ', '-')}-${cfg.versionName.replace(Regex("[^\\w.-]"), "")}.apk"); dir(h).listFiles().orEmpty().filter { it.name.endsWith(".apk") || it.name.endsWith(".unsigned") }.forEach { it.delete() }
        val need = File(c.applicationInfo.sourceDir).length() * 2 + 20_000_000; if (dir(h).usableSpace < need) throw PackException("Exporting needs about ${need / 1_000_000} MB of free storage")
        Packager.build(PackJob(File(c.applicationInfo.sourceDir), out, ExportPlan.spec(u, cfg, allowed, permissions(c)), mapOf("app/project.json" to h.backups.encode(pack).toByteArray(), "app/config.json" to FlowrivoJson.encodeToString(ExportConfig.serializer(), cfg).toByteArray()), art(c, s), cfg.notice, keyOrNew(h), Slots(R.drawable.ic_status, R.plurals.watching)), progress)
        // Android's own reader has the last word on whether this is an app.
        @Suppress("DEPRECATION") val i = c.packageManager.getPackageArchiveInfo(out.path, 0); if (i == null || i.packageName != s.id) { out.delete(); throw PackException("Android can't read the finished app. This is a fault in Flowrivo, not in your project") }
        return out
    }
    private val PLAIN = setOf("appCheck", "appCheckMs", "reliableAlarms", "wifiScanSec", "btScanSec", "cellCheckSec", "locationSec", "sensorsWhenOff", "shakeLevel", "theme", "dynamicColor", "amoled"); private val PERSONAL = setOf("aiProvider", "aiModel", "aiBaseUrl", "mqttHost", "mqttPort", "mqttUser", "mqttTls")
    /** Each value carries its kind, because the app that reads it has no settings yet to compare with. */
    private fun settings(h: Hub, personal: Boolean) = h.prefs.raw().filterKeys { it in PLAIN || personal && it in PERSONAL }.mapNotNull { (k, v) -> when (v) { is Boolean -> k to "b:$v"; is Int -> k to "i:$v"; is String -> k to "s:$v"; else -> null } }.toMap()
}
