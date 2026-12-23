package com.riyadm.flowrivo.actions

import android.app.KeyguardManager
import android.content.Intent
import android.hardware.biometrics.BiometricManager
import android.speech.RecognizerIntent
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.prompt.*
import kotlinx.coroutines.withTimeoutOrNull

object InputActions {
    private fun Fields.close(def: Int = 30, legacy: Int = -1) = number("timeout", "Close after", def, 0, unit = "s", legacy = legacy, advanced = true, hint = "0 stays open")
    private fun Fields.locked(legacy: Int = -1) = switch("locked", "Show over the lock screen", legacy = legacy, advanced = true)
    private suspend fun StepScope.ask(p: Prompt): Answer = Prompts.ask(hub, p, (intOpt("timeout") ?: 0) * 1000L, spec.field("locked") != null && bool("locked")) { text, need -> fail(text, need) }
    private fun StepScope.buttons() = listOf("b1", "b2", "b3").mapNotNull { opt(it) }

    val all = actions(Category.INPUT) {
        action("ask.message", "Message box", "Show a message and wait for a button", 377, 550, needs = setOf(Need.OVERLAY), keywords = "dialog popup text alert confirm", form = {
            text("title", "Title", legacy = 1); long("text", "Text", legacy = 2); text("b1", "First button", "OK", legacy = 3); text("b2", "Second button", legacy = 4); text("b3", "Third button", legacy = 5); close(0, 6); switch("html", "Text is HTML", legacy = 7, advanced = true); switch("must", "Fail if closed without a button", advanced = true); text("image", "Picture", legacy = 8, type = FieldType.IMAGE, advanced = true); locked()
            out("button", "Button pressed"); out("button_index", "Button number")
        }) { val a = ask(Prompt.Message(str("title"), str("text"), buttons().ifEmpty { listOf("OK") }, bool("html"), str("image"))); if (a.cancelled && bool("must")) fail("Closed without an answer"); set("button", a.button); set("button_index", a.index) }
        action("ask.input", "Ask for text", "Let someone type an answer", 360, 595, needs = setOf(Need.OVERLAY), keywords = "input dialog query prompt", form = {
            text("title", "Title", required = true); long("text", "Question"); text("default", "Already filled in"); close(0); choice("type", "Keyboard", "text" to "Text", "multi" to "Several lines", "number" to "Number", "decimal" to "Decimal", "email" to "Email", "phone" to "Phone", "url" to "Web address", "password" to "Password", "pin" to "PIN"); switch("select", "Select the filled-in text", advanced = true); variable("var", "Save answer in", "input"); switch("must", "Fail if cancelled", advanced = true); locked()
            out("input", "What was typed")
        }) { val a = ask(Prompt.Input(str("title"), str("text"), str("default"), choice("type"), bool("select"))); if (a.cancelled) { if (bool("must")) fail("Cancelled"); set(opt("var") ?: "input", null) } else set(opt("var") ?: "input", a.text) }
        action("ask.list", "Choose from a list", "Pick one item or several", 378, 551, needs = setOf(Need.OVERLAY), keywords = "menu dialog select", form = {
            choice("mode", "Pick", "single" to "One item", "multi" to "Several items", legacy = 1); text("title", "Title", required = true, legacy = 2); long("items", "Items", required = true, hint = "a,b,c or %list(), or one per line", legacy = 3); text("selected", "Already chosen", legacy = 4, advanced = true); long("text", "Text above the list", legacy = 13, advanced = true); text("b1", "First button", legacy = 6, advanced = true); text("b2", "Second button", legacy = 7, advanced = true); text("b3", "Third button", legacy = 8, advanced = true); close(0, 9); switch("nofilter", "Hide the search box", legacy = 12, advanced = true); switch("must", "Fail if cancelled", advanced = true); locked()
            task("long", "On long press, run", false, legacy = 5, advanced = true); out("selected", "Chosen items", true); out("selected_index", "Positions", true); out("button", "Button pressed"); out("item", "First chosen item")
        }) {
            // A list can be named plainly, such as %names, as well as with brackets.
            val named = raw("items").trim().takeIf { it.startsWith("%") && VAR_NAME.matches(it.drop(1)) }?.let { vars.array(it.drop(1)).values.toList() }.orEmpty()
            val items = named.ifEmpty { str("items").let { if (it.trimStart().startsWith("[")) Structured.json(it, "()") ?: listOf(it) else if ('\n' in it) it.lines().filter(String::isNotBlank) else Items.parse(raw("items"), vars, Expander(vars)) } }
            if (items.isEmpty()) fail("The list is empty, so there's nothing to choose from")
            val a = ask(Prompt.Choose(str("title"), str("text"), items, choice("mode") == "multi", str("selected").split(',').filter { it.isNotBlank() }, buttons(), !bool("nofilter"))); if (a.cancelled && bool("must")) fail("Nothing was chosen")
            setList("selected", a.picks.map { items[it] }); setList("selected_index", a.picks.map { "${it + 1}" }); set("button", a.button.ifEmpty { null }); set("item", a.picks.firstOrNull()?.let { items[it] })
            if (a.long) opt("long")?.let { hub.runTask(it, mapOf("item" to items[a.picks[0]]), run.task.name) }
        }
        action("ask.pick", "Pick a value", "Date, time, colour, app, file, contact and more", 390, needs = setOf(Need.OVERLAY), keywords = "chooser date time color file contact", form = {
            choice("type", "Pick a", "date" to "Date", "time" to "Time", "color" to "Colour", "number" to "Number", "app" to "App", "file" to "File", "folder" to "Folder", "contact" to "Contact", "icon" to "Icon", "place" to "Place", "task" to "Task", "yesno" to "Yes or no", "truefalse" to "True or false"); text("title", "Title"); text("default", "Start at"); close(0); variable("var", "Save in", "input"); out("input", "What was picked")
        }) {
            val t = choice("type"); val v = opt("var") ?: "input"
            val r: String? = when (t) {
                "file" -> Results.start(hub, Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), ::fail2)?.data?.also { u -> runCatching { ctx.contentResolver.takePersistableUriPermission(u, Intent.FLAG_GRANT_READ_URI_PERMISSION) } }?.toString()
                "folder" -> Results.start(hub, Intent(Intent.ACTION_OPEN_DOCUMENT_TREE), ::fail2)?.data?.toString()
                "contact" -> Results.start(hub, Intent(Intent.ACTION_PICK, android.provider.ContactsContract.CommonDataKinds.Phone.CONTENT_URI), ::fail2)?.data?.let { u -> ctx.contentResolver.query(u, arrayOf("data1", "display_name"), null, null, null)?.use { c -> if (c.moveToFirst()) { set("contact_name", c.getString(1)); c.getString(0) } else null } }
                "yesno", "truefalse" -> { val b = if (t == "yesno") listOf("Yes", "No") else listOf("True", "False"); val a = ask(Prompt.Message(str("title"), "", b, false, "")); if (a.cancelled) null else b.firstOrNull { it == a.button }?.lowercase() }
                else -> ask(Prompt.Pick(t, str("title"), str("default"))).let { if (it.cancelled) null else it.text }
            }
            set(v, r)
        }
        action("ask.tasks", "Pop-up with tasks", "A message with up to three buttons, each running a task", 552, needs = setOf(Need.OVERLAY), keywords = "popup buttons menu choose", form = { long("text", "Text"); text("title", "Title", advanced = true); task("t1", "First button runs", false); task("t2", "Second button runs", false); task("t3", "Third button runs", false); close(0); locked(); out("button", "Task chosen") }) {
            val l = listOf("t1", "t2", "t3").mapNotNull { opt(it) }.map { hub.store.now.findTask(it) ?: fail("There's no task called \"$it\"") }; if (l.isEmpty()) fail("Choose at least one task")
            val a = ask(Prompt.Message(str("title"), str("text"), l.map { it.name }, false, "")); val t = if (a.cancelled) null else l.firstOrNull { it.name == a.button }; set("button", t?.name); t?.let { hub.runTask(it.id, emptyMap(), run.task.name) }
        }
        action("ask.progress", "Progress box", "Show, update or close a progress box", 391, needs = setOf(Need.OVERLAY), keywords = "loading bar spinner", form = { choice("do", "Do", "show" to "Show or update", "hide" to "Close", legacy = 1); text("title", "Title", legacy = 2); long("text", "Text", legacy = 3); number("progress", "Progress", null, legacy = 8, hint = "Empty shows a spinner"); number("max", "Out of", 100, 1, legacy = 9) }) { if (choice("do") == "hide") Prompts.progress(hub, null) { t, n -> fail(t, n) } else Prompts.progress(hub, Prompt.Progress(str("title"), str("text"), intOpt("progress"), int("max", 100))) { t, n -> fail(t, n) } }
        action("ask.confirm_identity", "Fingerprint or PIN check", "Make sure it's really you", 314, needs = setOf(Need.OVERLAY), minSdk = 28, keywords = "biometric authentication security", form = {
            choice("type", "Accept", "credential" to "PIN, pattern or password", "biometric" to "Fingerprint or face", default = "biometric", legacy = 0); text("title", "Title", "Confirm it's you", true, legacy = 1); text("subtitle", "Subtitle", legacy = 2); text("text", "Description", legacy = 3, advanced = true); text("cancel", "Cancel button", "Cancel", legacy = 4, advanced = true); switch("also", "Allow PIN as a fallback", true, legacy = 9); number("timeout", "Give up after", 60, 5, unit = "s", legacy = 7, advanced = true); switch("must", "Stop the task if it fails", true); variable("var", "Save result in", legacy = 6, advanced = true); out("auth_ok", "true when confirmed")
        }) {
            if (!sys<KeyguardManager>().isDeviceSecure) fail("Set a screen lock first")
            val a = ask(Prompt.Biometric(str("title"), str("subtitle"), str("text"), str("cancel"), choice("type") == "credential" || bool("also"), choice("type") == "biometric")); set("auth_ok", !a.cancelled); result("var", !a.cancelled); if (a.cancelled && bool("must")) fail(a.text.ifBlank { "Not confirmed" })
        }
        action("ask.voice", "Listen", "Turn speech into text", 903, needs = setOf(Need.OVERLAY), keywords = "voice dictation speech recognition", form = { text("title", "Prompt", "Speak now", legacy = 0); choice("model", "Good for", "free" to "Sentences", "web" to "Short searches", legacy = 1, advanced = true); text("lang", "Language", hint = "en-GB", legacy = 2, advanced = true); number("max", "Alternatives", 1, 1, 20, legacy = 3, advanced = true); number("timeout", "Give up after", 30, 3, unit = "s", legacy = 4, advanced = true); variable("var", "Save in", "voice"); out("voice", "What was heard"); out("voices", "All alternatives", true) }) {
            val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, if (choice("model") == "web") RecognizerIntent.LANGUAGE_MODEL_WEB_SEARCH else RecognizerIntent.LANGUAGE_MODEL_FREE_FORM).putExtra(RecognizerIntent.EXTRA_PROMPT, str("title")).putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, int("max", 1)); opt("lang")?.let { i.putExtra(RecognizerIntent.EXTRA_LANGUAGE, it) }
            val r = withTimeoutOrNull(int("timeout", 30) * 1000L) { Results.start(hub, i, ::fail2) }?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS).orEmpty(); set(opt("var") ?: "voice", r.firstOrNull()); setList("voices", r); if (r.isEmpty()) fail("Didn't hear anything")
        }
        action("ask.photos", "Pick photos", "Choose from the gallery, no permission needed", 407, needs = setOf(Need.OVERLAY), keywords = "gallery image picker", form = { number("max", "At most", 1, 1, 100, legacy = 1); choice("mime", "Show", "*/*" to "Photos and videos", "image/*" to "Photos", "video/*" to "Videos", default = "image/*"); switch("copy", "Copy into Flowrivo's folder", true, legacy = 3, advanced = true); out("photos", "Files or links", true) }) {
            val r = Results.start(hub, (if (has(33)) Intent(android.provider.MediaStore.ACTION_PICK_IMAGES).apply { if (int("max", 1) > 1) putExtra(android.provider.MediaStore.EXTRA_PICK_IMAGES_MAX, int("max").coerceAtMost(android.provider.MediaStore.getPickImagesMaxLimit())) } else Intent(Intent.ACTION_GET_CONTENT).putExtra(Intent.EXTRA_ALLOW_MULTIPLE, int("max", 1) > 1)).apply { if (choice("mime") != "*/*" || !has(33)) type = choice("mime") }, ::fail2)
            val u = r?.clipData?.let { c -> (0 until c.itemCount).map { c.getItemAt(it).uri } } ?: listOfNotNull(r?.data); if (u.isEmpty()) fail("Nothing was picked")
            setList("photos", if (!bool("copy")) u.map { it.toString() } else u.map { x -> val ext = android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(ctx.contentResolver.getType(x)) ?: "jpg"; java.io.File(ctx.cacheDir, "picked").apply { mkdirs() }.resolve("${newId()}.$ext").also { f -> ctx.contentResolver.openInputStream(x)!!.use { i -> f.outputStream().use { i.copyTo(it) } } }.path })
        }
        action("ask.lock", "Lock with a code", "Cover the screen until a code is typed", 15, needs = setOf(Need.OVERLAY), keywords = "app lock pin parental", form = { text("title", "Title", legacy = 0); text("key", "Code", required = true, legacy = 1); switch("cancel", "Allow going back", true, legacy = 2); switch("remember", "Remember until the screen turns off", legacy = 3) }) {
            if (bool("remember") && LockMemory.open(ctx, run.task.id)) return@action
            val a = ask(Prompt.Code(str("title").ifBlank { "Locked" }, req("key"), bool("cancel"))); if (a.cancelled) { Access.service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME) ?: open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)); fail("Not unlocked") }
            if (bool("remember")) LockMemory.remember(ctx, run.task.id)
        }
        action("ask.html", "Web pop-up", "Show your own HTML in a window", 941, needs = setOf(Need.OVERLAY), keywords = "html", form = { code("html", "HTML", "<h2>Hello %name</h2>", legacy = 0); close(0, 2); locked(3) }) { ask(Prompt.Html(expand(raw("html")))) }
    }
    private fun fail2(t: String, n: Need?): Nothing = throw StepFailure(t, n)
}

/** Remembers opened locks until the screen next turns off. */
object LockMemory {
    private val open = HashSet<String>(); private var hooked = false
    @Synchronized fun remember(c: android.content.Context, id: String) { if (!hooked) { hooked = true; androidx.core.content.ContextCompat.registerReceiver(c, object : android.content.BroadcastReceiver() { override fun onReceive(x: android.content.Context, i: Intent) { open.clear() } }, android.content.IntentFilter(Intent.ACTION_SCREEN_OFF), 2) }; open += id }
    @Synchronized fun open(c: android.content.Context, id: String) = id in open
}
