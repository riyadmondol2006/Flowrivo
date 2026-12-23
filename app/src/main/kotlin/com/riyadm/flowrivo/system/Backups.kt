package com.riyadm.flowrivo.system

import android.content.Context
import android.net.Uri
import androidx.core.net.toUri
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.engine.TriggerRegistry
import kotlinx.coroutines.*
import kotlinx.serialization.Serializable
import java.io.File
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter

/** A shareable bundle: plain JSON that reads well in a diff. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class Pack(val app: String = "Flowrivo", @kotlinx.serialization.EncodeDefault val format: Int = Workspace.CURRENT_FORMAT, val made: String = "", val title: String = "", val note: String = "", val projects: List<Project> = emptyList(), val flows: List<FlowDef> = emptyList(), val tasks: List<TaskDef> = emptyList(), val screens: List<ScreenDef> = emptyList(), val tiles: List<TileDef> = emptyList(), val variables: Map<String, String> = emptyMap())

class Backups(private val ctx: Context, private val hub: Hub) {
    private val dir get() = File(ctx.filesDir, "backups").apply { mkdirs() }
    private fun stamp() = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss"))

    fun schedule() { hub.scope.launch(Dispatchers.IO) { while (true) { delay(60_000); if (hub.prefs.autoBackup && System.currentTimeMillis() - hub.prefs.lastBackup !in 0..86_400_000 && hub.store.now.let { it.tasks.isNotEmpty() || it.flows.isNotEmpty() }) runCatching { make(null, true) }.onFailure { hub.notices.backupFailed(it.message ?: "Android wouldn't save the file") }; delay(3_600_000) } } }

    private fun bundle(vars: Boolean) = hub.store.now.let { w -> Pack(made = LocalDateTime.now().toString(), title = "Backup", projects = w.projects, flows = w.flows, tasks = w.tasks, screens = w.screens, tiles = w.tiles, variables = if (vars) hub.globals.snapshot() else emptyMap()) }
    fun encode(b: Pack) = FlowrivoJson.encodeToString(Pack.serializer(), b)

    /** Writes to [to], or to the app's own history plus the folder the user chose. */
    fun make(to: File?, vars: Boolean): String {
        val text = encode(bundle(vars))
        if (to != null) { to.parentFile?.mkdirs(); to.writeText(text); return to.path }
        val f = keep(text)
        if (hub.prefs.backupFolder.isNotBlank()) runCatching { val tree = hub.prefs.backupFolder.toUri(); val d = android.provider.DocumentsContract.buildDocumentUriUsingTree(tree, android.provider.DocumentsContract.getTreeDocumentId(tree)); val u = android.provider.DocumentsContract.createDocument(ctx.contentResolver, d, "application/json", f.name)!!; ctx.contentResolver.openOutputStream(u)!!.use { it.write(text.toByteArray()) } }.onFailure { throw StepFailure("The backup was saved on this phone, but not in the folder you chose. Pick the folder again in Backups") }
        return f.path
    }
    private fun keep(text: String): File {
        // Written under another name first, so a backup that was cut short never looks like a good one.
        val f = File(dir, "flowrivo_${stamp()}.json"); val part = File(ctx.cacheDir, "${f.name}.part")
        try { part.writeText(text); if (!part.renameTo(f)) throw java.io.IOException("rename failed") } catch (e: java.io.IOException) { part.delete(); throw StepFailure("The backup couldn't be saved. Check that the phone has free space") }
        list().drop(hub.prefs.keepBackups.coerceAtLeast(1)).forEach { it.delete() }
        hub.prefs.lastBackup = System.currentTimeMillis(); return f
    }
    fun list(): List<File> = dir.listFiles().orEmpty().sortedByDescending { it.name }
    fun restore(f: File) { val b = decode(f.readBytes()).bundle; keep(encode(bundle(true))); hub.store.edit("Restore backup") { Workspace(projects = b.projects.ifEmpty { Workspace().projects }, flows = b.flows, tasks = b.tasks, screens = b.screens, tiles = b.tiles) }; if (b.variables.isNotEmpty()) hub.globals.replaceAll(b.variables) }

    /** Everything an item needs to work somewhere else: its tasks, the tasks those run, and its screens. */
    fun export(flows: List<FlowDef>, tasks: List<TaskDef>, screens: List<ScreenDef> = emptyList(), title: String = "", note: String = ""): Pack {
        val w = hub.store.now; val t = LinkedHashMap<String, TaskDef>(); val s = LinkedHashMap<String, ScreenDef>()
        fun ui(n: UiNode) { n.walk().forEach { it.events.values.forEach { e -> w.task(e.taskId)?.let { x -> task(x, t, s, w, ::ui) } } } }
        flows.forEach { f -> listOf(f.enterTaskId, f.exitTaskId).forEach { id -> w.task(id)?.let { task(it, t, s, w, ::ui) } } }; tasks.forEach { task(it, t, s, w, ::ui) }; screens.forEach { s[it.id] = it; ui(it.root) }
        return Pack(made = LocalDateTime.now().toString(), title = title, note = note, flows = flows.map { it.copy(projectId = Project.DEFAULT_ID) }, tasks = t.values.map { it.copy(projectId = Project.DEFAULT_ID) }, screens = s.values.map { it.copy(projectId = Project.DEFAULT_ID) })
    }
    private fun task(x: TaskDef, t: MutableMap<String, TaskDef>, s: MutableMap<String, ScreenDef>, w: Workspace, ui: (UiNode) -> Unit) {
        if (t.put(x.id, x) != null) return
        w.task(x.errorTaskId)?.let { task(it, t, s, w, ui) }
        x.steps.forEach { st -> if (st.type.startsWith(TaskRunner.CUSTOM_PREFIX)) w.task(st.type.removePrefix(TaskRunner.CUSTOM_PREFIX))?.let { task(it, t, s, w, ui) }; w.task(st.onError.taskId)?.let { task(it, t, s, w, ui) }; hub.actions.find(st.type)?.spec?.fields.orEmpty().forEach { f -> val v = st.args[f.key].orEmpty(); if (v.isBlank()) return@forEach; if (f.type == FieldType.TASK) w.findTask(v)?.let { task(it, t, s, w, ui) }; if (f.type == FieldType.SCREEN) w.screen(v)?.let { d -> if (s.put(d.id, d) == null) ui(d.root) } } }
    }

    class Incoming(val bundle: Pack, val unsupported: Map<String, Int>, val fromTasker: Boolean, val notes: List<String> = emptyList()) {
        /** Inputs that whoever made this left for you to fill in. The same one in several tasks is asked for once. */
        val asks: List<ParamDef> get() = bundle.tasks.flatMap { it.params }.filter { it.ask }.distinctBy { cleanName(it.name) }
        fun answered(a: Map<String, String>) = Incoming(bundle.copy(tasks = bundle.tasks.map { t -> t.copy(params = t.params.map { p -> if (p.ask) p.copy(default = a[cleanName(p.name)] ?: p.default) else p }) }), unsupported, fromTasker, notes)
        /** Permissions the imported steps and triggers will ask for. */
        val needs: Set<Need> get() = bundle.tasks.flatMap { t -> t.steps.mapNotNull { s -> Hub.get.actions.find(s.type)?.spec?.needs } }.flatten().toSet() + bundle.flows.flatMap { f -> f.trigger.leaves().mapNotNull { TriggerRegistry.find(it.type)?.spec?.needs } }.flatten()
        /** Steps worth a second look when the file came from somebody else. */
        val risky: List<String> get() = bundle.tasks.flatMap { t -> t.steps.filter { it.type in RISKY }.map { "${t.name}: ${Hub.get.actions.find(it.type)?.spec?.title}" } }.distinct()
    }
    fun decode(bytes: ByteArray): Incoming {
        if (bytes.size > 30_000_000) throw StepFailure("That file is too large to be a Flowrivo export")
        val text = String(bytes).trimStart('\uFEFF', ' ', '\n', '\r')
        if (isLink(text)) return decode(unpack(text))
        if (text.startsWith("<")) { val r = TaskerImport(hub.actions, TriggerRegistry::byCode, { com.riyadm.flowrivo.engine.Switches.covers(hub, it) }).read(text.byteInputStream()); return Incoming(Pack(title = "From Tasker", projects = r.projects, flows = r.flows, tasks = r.tasks, screens = r.screens, variables = r.variables), r.unsupported, true, r.notes) }
        if ("taskernet.com" in text.take(200)) throw StepFailure("TaskerNet pages can't be read directly. Import the project in Tasker, export it as XML and choose that file here")
        val pack = try { FlowrivoJson.decodeFromJsonElement(Pack.serializer(), Formats.upgrade(FlowrivoJson.parseToJsonElement(text) as? kotlinx.serialization.json.JsonObject ?: throw IllegalArgumentException())) } catch (e: NewerFormat) { throw StepFailure("This was made by a newer version of Flowrivo. Update the app, then import it") } catch (e: Exception) { throw StepFailure("This isn't a Flowrivo or Tasker export") }
        return Incoming(pack, emptyMap(), false)
    }

    /** Adds a bundle. Same ids replace the old copy (an update); every flow arrives switched off. */
    fun add(i: Incoming, projectId: String?, update: Boolean): Int {
        val b = i.bundle; val w0 = hub.store.now
        val clash = (b.tasks.map { it.id } + b.flows.map { it.id } + b.screens.map { it.id }).filter { id -> w0.task(id) != null || w0.flow(id) != null || w0.screens.any { it.id == id } }.toSet()
        // Ids end up in file names and links, and anyone can type anything into a shared file.
        val odd = (b.tasks.map { it.id } + b.flows.map { it.id } + b.screens.map { it.id }).filterNot(::isPlainId)
        val fresh = (if (update) odd else clash + odd).associateWith { newId() }; fun r(id: String?) = id?.let { fresh[it] ?: it }
 fun args(m: Map<String, String>) = m.mapValues { (_, v) -> fresh[v] ?: v }
        fun ui(n: UiNode): UiNode = n.copy(events = n.events.mapValues { (_, e) -> e.copy(taskId = r(e.taskId)) }, children = n.children.map(::ui))
 fun tr(n: TriggerNode): TriggerNode = when (n) { is TriggerNode.Leaf -> n.copy(args = args(n.args)); is TriggerNode.Group -> n.copy(children = n.children.map(::tr)) }
        val made = b.projects.filter { p -> w0.projects.none { it.id == p.id } }; fun p(id: String) = projectId ?: if (made.any { it.id == id } || w0.projects.any { it.id == id }) id else Project.DEFAULT_ID
        // "Use as action" also offers a task to AI assistants, so that's for the user to switch on, not the file.
        val tasks = b.tasks.map { t -> t.copy(id = r(t.id)!!, asAction = t.asAction && w0.task(r(t.id))?.asAction == true, projectId = p(t.projectId), errorTaskId = r(t.errorTaskId), steps = t.steps.map { s -> s.copy(type = if (s.type.startsWith("my.")) "my." + r(s.type.drop(3)) else s.type, args = args(s.args), onError = s.onError.copy(taskId = r(s.onError.taskId))) }) }
        val flows = b.flows.map { f -> f.copy(id = r(f.id)!!, projectId = p(f.projectId), enabled = false, needsReview = true, enterTaskId = r(f.enterTaskId), exitTaskId = r(f.exitTaskId), trigger = tr(f.trigger) as TriggerNode.Group) }; val screens = b.screens.map { s -> s.copy(id = r(s.id)!!, projectId = p(s.projectId), root = ui(s.root)) }
        hub.store.edit("Import ${b.title.ifBlank { "items" }}") { w -> val ti = tasks.map { it.id }.toSet(); val fi = flows.map { it.id }.toSet(); val si = screens.map { it.id }.toSet(); w.copy(projects = w.projects + if (projectId == null) made else emptyList(), tasks = w.tasks.filter { it.id !in ti } + tasks, flows = w.flows.filter { it.id !in fi } + flows, screens = w.screens.filter { it.id !in si } + screens) }
        // A stored variable hides a built-in one of the same name, so an imported %BATT would fix the battery level for good.
        val ours = hub.builtins.all.map { it.name }.toSet(); b.variables.forEach { (k, v) -> if (hub.globals.get(k) == null && isGlobalName(k) && k !in ours) hub.globals.set(k, v) }
        return tasks.size + flows.size + screens.size
    }
    suspend fun importQuietly(b: ByteArray): Int = add(decode(b), null, true)
    companion object {
        private val LINK = Regex("^\\s*tasker(task|profile|project)://.+", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
        fun isLink(text: String) = LINK.matches(text)
        /** Tasker can also share something as one long link: a word, then the packed file. */
        internal fun unpack(link: String): ByteArray = try {
            val raw = java.util.Base64.getMimeDecoder().decode(java.net.URLDecoder.decode(link.trim().substringAfter("://").replace("+", "%2B"), "UTF-8").replace('-', '+').replace('_', '/'))
            java.util.zip.GZIPInputStream(raw.inputStream()).use { z -> z.readNBytesUpTo(30_000_001) }
        } catch (e: java.io.IOException) { throw StepFailure("That link is cut off or damaged. Copy all of it") } catch (e: IllegalArgumentException) { throw StepFailure("That link is cut off or damaged. Copy all of it") }
        private fun java.io.InputStream.readNBytesUpTo(max: Int): ByteArray { val o = java.io.ByteArrayOutputStream(); val b = ByteArray(16_384); while (o.size() < max) { val n = read(b); if (n < 0) break; o.write(b, 0, n) }; return o.toByteArray() }
        internal val RISKY = setOf("code.shell", "code.java", "code.js", "code.js_file", "code.adb", "code.termux", "phone.sms", "phone.call", "phone.sms_data", "phone.ussd", "phone.answer", "file.delete", "file.delete_folder", "file.sql", "app.install", "app.uninstall", "app.clear_data", "set.custom", "sys.device_owner", "sys.accessibility", "sys.reboot", "sys.intent", "sys.provider", "net.request", "net.post", "net.get", "net.socket", "app.permission", "ui.type", "media.record", "media.photo", "disp.record", "disp.screenshot", "fl.setting", "fl.import", "fl.token", "fl.plugin", "drive.upload", "drive.download", "drive.trash", "drive.sign_in") }
}
