package com.riyadm.flowrivo.ui.prompt

import android.app.Activity
import android.content.Intent
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import android.nfc.NfcAdapter
import android.nfc.tech.Ndef
import android.nfc.tech.NdefFormatable
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.webkit.WebView
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager.Authenticators.*
import androidx.camera.core.*
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.fromHtml
import androidx.compose.ui.text.input.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import coil3.compose.AsyncImage
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors

sealed interface Prompt {
    data class Message(val title: String, val text: String, val buttons: List<String>, val html: Boolean, val image: String) : Prompt
    data class Input(val title: String, val text: String, val start: String, val kind: String, val select: Boolean) : Prompt
    data class Choose(val title: String, val text: String, val items: List<String>, val multi: Boolean, val chosen: List<String>, val buttons: List<String>, val filter: Boolean) : Prompt
    data class Pick(val kind: String, val title: String, val start: String) : Prompt
    data class Progress(val title: String, val text: String, val value: Int?, val max: Int) : Prompt
    data class Biometric(val title: String, val subtitle: String, val text: String, val cancel: String, val credential: Boolean, val finger: Boolean) : Prompt
    data class Code(val title: String, val code: String, val cancel: Boolean) : Prompt
    data class Html(val html: String) : Prompt
}
data class Answer(val cancelled: Boolean = false, val text: String = "", val button: String = "", val index: Int = 0, val picks: List<Int> = emptyList(), val long: Boolean = false)

object Prompts {
    internal val waiting = ConcurrentHashMap<String, Pair<Prompt, CompletableDeferred<Answer>>>()
    internal val progress = MutableStateFlow<Prompt.Progress?>(null)
    internal fun ready(hub: Hub, fail: (String, Need?) -> Nothing) { if (!AppState.visible && !Settings.canDrawOverlays(hub.app)) fail("Allow Flowrivo to display over other apps, so it can show this while you're elsewhere", Need.OVERLAY) }
    suspend fun ask(hub: Hub, p: Prompt, timeoutMs: Long, locked: Boolean = false, fail: (String, Need?) -> Nothing): Answer {
        ready(hub, fail); val id = newId(); val d = CompletableDeferred<Answer>(); waiting[id] = p to d
        try { withContext(Dispatchers.Main) { hub.app.startActivity(Intent(hub.app, PromptActivity::class.java).putExtra("id", id).putExtra("locked", locked).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) }
            return if (timeoutMs > 0) withTimeoutOrNull(timeoutMs) { d.await() } ?: Answer(true) else d.await() } finally { waiting.remove(id); d.complete(Answer(true)) }
    }
    suspend fun progress(hub: Hub, p: Prompt.Progress?, fail: (String, Need?) -> Nothing) { val was = progress.value; progress.value = p; if (p != null && was == null) { ready(hub, fail); withContext(Dispatchers.Main) { hub.app.startActivity(Intent(hub.app, PromptActivity::class.java).putExtra("progress", true).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) } } }
}

/** Lights the screen and shows this window above the lock screen. */
internal fun Activity.overLock() = if (Build.VERSION.SDK_INT >= 27) { setShowWhenLocked(true); setTurnScreenOn(true) } else @Suppress("DEPRECATION") window.addFlags(android.view.WindowManager.LayoutParams.FLAG_SHOW_WHEN_LOCKED or android.view.WindowManager.LayoutParams.FLAG_TURN_SCREEN_ON)

class PromptActivity : androidx.fragment.app.FragmentActivity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); if (intent.getBooleanExtra("locked", false)) overLock(); enableEdgeToEdge(); val hub = Hub.get
        if (intent.getBooleanExtra("progress", false)) { setContent { val p by Prompts.progress.collectAsState(); LaunchedEffect(p) { if (p == null) finish() }; FlowrivoTheme(hub.prefs) { p?.let { q -> com.riyadm.flowrivo.ui.widgets.Shade(); Box(Modifier.fillMaxSize(), Alignment.Center) { Surface(Modifier.padding(32.dp).widthIn(280.dp, 400.dp), shape = MaterialTheme.shapes.extraLarge, color = MaterialTheme.colorScheme.surfaceContainerHigh, shadowElevation = 6.dp) { Column(Modifier.padding(24.dp), Arrangement.spacedBy(16.dp)) { if (q.title.isNotEmpty()) Text(q.title, style = MaterialTheme.typography.headlineSmall); if (q.text.isNotEmpty()) Text(q.text, color = MaterialTheme.colorScheme.onSurfaceVariant); if (q.value == null) LinearProgressIndicator(Modifier.fillMaxWidth()) else LinearProgressIndicator({ q.value / q.max.toFloat().coerceAtLeast(1f) }, Modifier.fillMaxWidth()) } } } } } }; return }
        val (p, d) = Prompts.waiting[intent.getStringExtra("id")] ?: return finish()
        d.invokeOnCompletion { runOnUiThread { finish() } }; fun done(a: Answer) { d.complete(a) }
        if (p is Prompt.Biometric) return bio(p, ::done)
        setContent { FlowrivoTheme(hub.prefs) { BackHandler { if (p !is Prompt.Code || p.cancel) done(Answer(true)) }; com.riyadm.flowrivo.ui.widgets.Shade(); PromptBody(p, ::done) } }
    }
    private fun bio(p: Prompt.Biometric, done: (Answer) -> Unit) {
        val auth = (if (p.finger) BIOMETRIC_WEAK else 0) or if (p.credential) DEVICE_CREDENTIAL else 0; val i = androidx.biometric.BiometricPrompt.PromptInfo.Builder().setTitle(p.title).setSubtitle(p.subtitle.ifBlank { null }).setDescription(p.text.ifBlank { null }); i.setAllowedAuthenticators(if (auth == DEVICE_CREDENTIAL && Build.VERSION.SDK_INT < 30) BIOMETRIC_WEAK or DEVICE_CREDENTIAL else auth); if (!p.credential) i.setNegativeButtonText(p.cancel.ifBlank { "Cancel" })
        androidx.biometric.BiometricPrompt(this, androidx.core.content.ContextCompat.getMainExecutor(this), object : androidx.biometric.BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: androidx.biometric.BiometricPrompt.AuthenticationResult) = done(Answer())
 override fun onAuthenticationError(c: Int, s: CharSequence) = done(Answer(true, "$s")) }).authenticate(i.build())
    }
    override fun onDestroy() { super.onDestroy(); if (isFinishing && !isChangingConfigurations) Prompts.waiting[intent.getStringExtra("id").orEmpty()]?.second?.complete(Answer(true)) }
}

@Composable private fun PromptBody(p: Prompt, done: (Answer) -> Unit) {
    when (p) {
        is Prompt.Message -> AlertDialog({ done(Answer(true)) }, title = p.title.takeIf { it.isNotBlank() }?.let { { Text(it) } }, text = { Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) { if (p.image.isNotBlank()) Picture(p.image, Modifier.fillMaxWidth().heightIn(max = 280.dp).clip(MaterialTheme.shapes.large)); if (p.text.isNotBlank()) Text(if (p.html) AnnotatedString.fromHtml(p.text) else AnnotatedString(p.text), style = MaterialTheme.typography.bodyLarge) } }, confirmButton = { TextButton({ done(Answer(button = p.buttons[0], index = 1)) }) { Text(p.buttons[0]) } }, dismissButton = if (p.buttons.size > 1) ({ p.buttons.drop(1).forEachIndexed { i, t -> TextButton({ done(Answer(button = t, index = i + 2)) }) { Text(t) } } }) else null)
        is Prompt.Input -> { val secret = p.kind == "password" || p.kind == "pin"; val first = { mutableStateOf(TextFieldValue(p.start, if (p.select) TextRange(0, p.start.length) else TextRange(p.start.length))) }
            // Turning the phone keeps what was typed, except for passwords: saved state leaves the app.
            var v by if (secret) remember { first() } else androidx.compose.runtime.saveable.rememberSaveable(stateSaver = TextFieldValue.Saver) { first() }; val fr = remember { FocusRequester() }; LaunchedEffect(Unit) { delay(120); runCatching { fr.requestFocus() } }; val ok = { done(Answer(text = v.text)) }
            AlertDialog({ done(Answer(true)) }, title = { Text(p.title) }, text = { Column(verticalArrangement = Arrangement.spacedBy(16.dp)) { if (p.text.isNotBlank()) Text(p.text); OutlinedTextField(v, { v = it }, Modifier.fillMaxWidth().focusRequester(fr), singleLine = p.kind != "multi", minLines = if (p.kind == "multi") 4 else 1, visualTransformation = if (secret) PasswordVisualTransformation() else VisualTransformation.None, keyboardOptions = KeyboardOptions(keyboardType = when (p.kind) { "number" -> KeyboardType.Number; "decimal" -> KeyboardType.Decimal; "email" -> KeyboardType.Email; "phone" -> KeyboardType.Phone; "url" -> KeyboardType.Uri; "password" -> KeyboardType.Password; "pin" -> KeyboardType.NumberPassword; else -> KeyboardType.Text }, capitalization = if (p.kind == "text" || p.kind == "multi") KeyboardCapitalization.Sentences else KeyboardCapitalization.None, imeAction = if (p.kind == "multi") ImeAction.Default else ImeAction.Done), keyboardActions = KeyboardActions(onDone = { ok() })) } }, confirmButton = { TextButton(ok) { Text("OK") } }, dismissButton = { TextButton({ done(Answer(true)) }) { Text("Cancel") } }) }
        is Prompt.Choose -> { var q by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("") }; val on = androidx.compose.runtime.saveable.rememberSaveable(saver = androidx.compose.runtime.saveable.listSaver({ it.toList() }, { it.toMutableStateList() })) { mutableStateListOf<Int>().apply { addAll(p.items.indices.filter { p.items[it] in p.chosen }) } }; val show = p.items.indices.filter { q.isBlank() || p.items[it].contains(q, true) }; val bt = p.buttons.ifEmpty { if (p.multi) listOf("OK") else emptyList() }
            AlertDialog({ done(Answer(true)) }, title = { Text(p.title) }, text = { Column { if (p.text.isNotBlank()) Text(p.text, Modifier.padding(bottom = 12.dp)); if (p.filter && p.items.size > 8 && androidx.compose.ui.platform.LocalConfiguration.current.screenHeightDp >= 480) OutlinedTextField(q, { q = it }, Modifier.fillMaxWidth().padding(bottom = 8.dp), placeholder = { Text("Search") }, singleLine = true); LazyColumn(Modifier.weight(1f, false)) { items(show) { i -> Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).semantics { if (p.multi) toggleableState = androidx.compose.ui.state.ToggleableState(i in on) else if (p.chosen.isNotEmpty()) selected = i in on }.combinedClickable(role = if (p.multi) androidx.compose.ui.semantics.Role.Checkbox else androidx.compose.ui.semantics.Role.Button, onLongClick = { done(Answer(picks = listOf(i), long = true)) }) { if (p.multi) { if (i in on) on.remove(i) else on.add(i) } else done(Answer(picks = listOf(i))) }.heightIn(min = 48.dp).padding(horizontal = 8.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) { if (p.multi) Checkbox(i in on, null) else if (p.chosen.isNotEmpty()) RadioButton(i in on, null); Text(p.items[i], style = MaterialTheme.typography.bodyLarge) } } } } }, confirmButton = { bt.forEachIndexed { x, t -> TextButton({ done(Answer(button = t, index = x + 1, picks = on.sorted())) }) { Text(t) } } }, dismissButton = { TextButton({ done(Answer(true)) }) { Text("Cancel") } }) }
        is Prompt.Pick -> PickBody(p, done)
        is Prompt.Code -> { var v by remember { mutableStateOf("") }; var bad by remember { mutableStateOf(false) }; val num = p.code.all { it.isDigit() }; Surface(Modifier.fillMaxSize()) { Column(Modifier.safeDrawingPadding().imePadding().fillMaxSize().padding(32.dp), Arrangement.spacedBy(20.dp, Alignment.CenterVertically), Alignment.CenterHorizontally) { Icon(IconArt.vector("lock"), null, Modifier.size(40.dp), MaterialTheme.colorScheme.primary); Text(p.title, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center); OutlinedTextField(v, { v = it; bad = false; if (it == p.code) done(Answer()) }, isError = bad, singleLine = true, label = { Text("Code") }, supportingText = if (bad) ({ Text("That's not the code") }) else null, visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = if (num) KeyboardType.NumberPassword else KeyboardType.Password, imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { if (v != p.code) { bad = true; v = "" } })); if (p.cancel) TextButton({ done(Answer(true)) }) { Text("Go back") } } } }
        is Prompt.Html -> WebPopup(p.html) { done(Answer(true)) }
        is Prompt.Progress, is Prompt.Biometric -> Unit
    }
}
/** Text with a few tags takes on the look of the app, in light and dark. A page that brings colours of its own gets the white it was made for. */
internal object PopupPage {
    private val OWN = Regex("<html|<!doctype|<style|color|background", RegexOption.IGNORE_CASE)
    fun plain(html: String) = !OWN.containsMatchIn(html)
    fun dress(html: String, ink: Int, link: Int): String {
        fun hex(c: Int) = "#%06x".format(c and 0xFFFFFF)
        return if (!plain(html)) html else "<!doctype html><meta name=\"viewport\" content=\"width=device-width,initial-scale=1\"><style>html{color:${hex(ink)};font-family:sans-serif;line-height:1.5}body{margin:20px 24px}a{color:${hex(link)}}</style>$html"
    }
}
@Composable private fun WebPopup(html: String, close: () -> Unit) = Box(Modifier.fillMaxSize(), Alignment.Center) {
    // Beside the page and not around it, or a screen reader would take the page for one big button.
    Box(Modifier.fillMaxSize().semantics { contentDescription = "Close" }.clickable(null, null, onClickLabel = "Close") { close() })
    val plain = PopupPage.plain(html); val page = PopupPage.dress(html, MaterialTheme.colorScheme.onSurface.toArgb(), MaterialTheme.colorScheme.primary.toArgb())
    Surface(Modifier.safeDrawingPadding().padding(24.dp).semantics { paneTitle = "Web page" }, shape = MaterialTheme.shapes.extraLarge, color = if (plain) MaterialTheme.colorScheme.surfaceContainerHigh else Color.White, shadowElevation = 6.dp) {
        AndroidView({ c -> /* A short page fills the card, so its own colour reaches the edges. */ object : WebView(c) { override fun onMeasure(w: Int, h: Int) { super.onMeasure(w, h); val least = (160 * resources.displayMetrics.density).toInt(); if (measuredHeight < least) setMeasuredDimension(measuredWidth, least) } }.apply { webViewClient = CalmWebClient(); if (plain) setBackgroundColor(0); settings.javaScriptEnabled = true; settings.allowFileAccess = false; loadDataWithBaseURL("https://screen.flowrivo.local/", page, "text/html", "utf-8", null) } }, Modifier.fillMaxWidth().heightIn(160.dp, 560.dp), onRelease = { it.destroy() })
    }
}
@Composable private fun PickBody(p: Prompt.Pick, done: (Answer) -> Unit) {
    val no = { done(Answer(true)) }; fun ok(s: String) = done(Answer(text = s))
    when (p.kind) {
        "date" -> { val s = rememberDatePickerState(runCatching { Dates.parse(p.start).atZone(java.time.ZoneId.systemDefault()).toLocalDate() }.getOrElse { java.time.LocalDate.now() }.atStartOfDay(java.time.ZoneOffset.UTC).toInstant().toEpochMilli()); DatePickerDialog(no, { TextButton({ s.selectedDateMillis?.let { ok(java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneOffset.UTC).toLocalDate().toString()) } ?: no() }) { Text("OK") } }, dismissButton = { TextButton(no) { Text("Cancel") } }) { DatePicker(s, title = if (p.title.isBlank()) null else ({ Text(p.title, Modifier.padding(start = 24.dp, top = 16.dp)) })) } }
        "time" -> TimeDialog(p.title.ifBlank { "Choose a time" }, p.start, no) { ok(it) }; "color" -> ColorDialog(p.start, no) { ok(it) }
        "app" -> Surface(Modifier.fillMaxSize()) { AppPicker(p.start, false, no) { ok(it) } }; "icon" -> Surface(Modifier.fillMaxSize()) { IconPicker(p.start, no) { ok(it) } }; "place" -> Surface(Modifier.fillMaxSize()) { PlacePicker(p.start, null, no) { a, _ -> ok(a) } }
        "task" -> { val t = Hub.get.store.now.tasks; PromptBody(Prompt.Choose(p.title.ifBlank { "Choose a task" }, "", t.map { it.name }, false, emptyList(), emptyList(), true)) { a -> done(if (a.cancelled) a else Answer(text = t[a.picks[0]].name)) } }
        else -> { PromptBody(Prompt.Input(p.title.ifBlank { "Enter a number" }, "", p.start, "decimal", true), done) }
    }
}

/** Starts system screens that hand something back, on behalf of tasks with no screen of their own. */
object Results {
    internal class Job(val kind: String, val intent: Intent? = null, val perms: List<String> = emptyList(), val file: File? = null, val front: Boolean = false, val flash: String = "off") { val done = CompletableDeferred<Any?>() }
    internal val jobs = ConcurrentHashMap<String, Job>()
    private suspend fun go(hub: Hub, j: Job, fail: (String, Need?) -> Nothing): Any? { Prompts.ready(hub, fail); val id = newId(); jobs[id] = j; try { withContext(Dispatchers.Main) { hub.app.startActivity(Intent(hub.app, ProxyActivity::class.java).putExtra("id", id).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_MULTIPLE_TASK)) }; val r = j.done.await(); if (r is StepFailure) fail(r.message.orEmpty(), r.fix); return r } finally { jobs.remove(id); j.done.complete(null) } }
    suspend fun start(hub: Hub, i: Intent, fail: (String, Need?) -> Nothing): Intent? = go(hub, Job("intent", i), fail) as? Intent
    suspend fun permissions(hub: Hub, p: List<String>, fail: (String, Need?) -> Nothing): Boolean = go(hub, Job("perms", perms = p), fail) == true
    suspend fun clipboard(hub: Hub, fail: (String, Need?) -> Nothing): String = go(hub, Job("clip"), fail) as? String ?: ""
    suspend fun photo(hub: Hub, f: File, front: Boolean, flash: String, fail: (String, Need?) -> Nothing) { withTimeoutOrNull(25_000) { go(hub, Job("photo", file = f, front = front, flash = flash), fail) } ?: fail("The camera didn't take a picture", null) }
    @Suppress("UNCHECKED_CAST") suspend fun scan(hub: Hub, fail: (String, Need?) -> Nothing): Pair<String, String> = go(hub, Job("scan"), fail) as? Pair<String, String> ?: fail("Nothing was scanned", null)
}

class ProxyActivity : ComponentActivity() {
    private val job by lazy { Results.jobs[intent.getStringExtra("id")] }
    private val forResult = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { r -> end(if (r.resultCode == Activity.RESULT_OK) r.data ?: Intent() else null) }
    private val forPerms = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { m -> end(m.values.all { it }) }
    private var clipDone = false
    private fun end(v: Any?) { job?.done?.complete(v); finish() }
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); val j = job ?: return finish(); j.done.invokeOnCompletion { runOnUiThread { finish() } }; if (b != null && (j.kind == "intent" || j.kind == "perms")) return
        when (j.kind) { "intent" -> try { forResult.launch(j.intent!!) } catch (e: Exception) { end(StepFailure("No app on this phone can do that")) }; "perms" -> forPerms.launch(j.perms.toTypedArray()); "photo" -> camera(j); "scan" -> scanner() }
    }
    override fun onWindowFocusChanged(on: Boolean) { super.onWindowFocusChanged(on); if (on && job?.kind == "clip" && !clipDone) { clipDone = true; end(Clip.read(this).orEmpty()) } }
    private fun camera(j: Results.Job) { val f = ProcessCameraProvider.getInstance(this); f.addListener({ try { val p = f.get(); val cap = ImageCapture.Builder().setFlashMode(when (j.flash) { "on" -> ImageCapture.FLASH_MODE_ON; "auto" -> ImageCapture.FLASH_MODE_AUTO; else -> ImageCapture.FLASH_MODE_OFF }).build(); val view = PreviewView(this).apply { alpha = 0.01f }; setContentView(view, android.view.ViewGroup.LayoutParams(8, 8)); val pre = androidx.camera.core.Preview.Builder().build().also { it.surfaceProvider = view.surfaceProvider }; p.unbindAll(); p.bindToLifecycle(this, if (j.front) CameraSelector.DEFAULT_FRONT_CAMERA else CameraSelector.DEFAULT_BACK_CAMERA, pre, cap)
        window.decorView.postDelayed({ cap.takePicture(ImageCapture.OutputFileOptions.Builder(j.file!!).build(), androidx.core.content.ContextCompat.getMainExecutor(this), object : ImageCapture.OnImageSavedCallback { override fun onImageSaved(r: ImageCapture.OutputFileResults) = end(true)
 override fun onError(e: ImageCaptureException) = end(StepFailure(if ("Exif" in e.message.orEmpty()) "The camera gave a picture that can't be read. Turn on \"Open the camera app instead\"" else "The camera failed: ${e.message}")) }) }, 900) } catch (e: Exception) { end(StepFailure("The camera isn't available")) } }, androidx.core.content.ContextCompat.getMainExecutor(this)) }
    private val ex by lazy { Executors.newSingleThreadExecutor() }
    private fun scanner() { enableEdgeToEdge(); setContent { FlowrivoTheme(Hub.get.prefs) { Box(Modifier.fillMaxSize().background(Color.Black)) { AndroidView({ c -> PreviewView(c).also { v -> val f = ProcessCameraProvider.getInstance(c); f.addListener({ runCatching { val p = f.get(); val pre = androidx.camera.core.Preview.Builder().build().also { it.surfaceProvider = v.surfaceProvider }; val an = ImageAnalysis.Builder().setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST).build(); an.setAnalyzer(ex) { im -> im.use { val pl = im.planes[0]; val y = ByteArray(pl.buffer.remaining()).also { pl.buffer.get(it) }; Codes.decode(com.google.zxing.PlanarYUVLuminanceSource(y, pl.rowStride, im.height, 0, 0, im.width, im.height, false))?.let { r -> runOnUiThread { end(r) } } } }; p.unbindAll(); p.bindToLifecycle(this@ProxyActivity, CameraSelector.DEFAULT_BACK_CAMERA, pre, an) }.onFailure { end(StepFailure("The camera isn't available")) } }, androidx.core.content.ContextCompat.getMainExecutor(this@ProxyActivity)) } }, Modifier.fillMaxSize()); Box(Modifier.align(Alignment.Center).size(240.dp).border(3.dp, Color.White, MaterialTheme.shapes.extraLarge)); Text("Point the camera at a code", Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(32.dp), Color.White, style = MaterialTheme.typography.titleMedium) } } } }
    override fun onDestroy() { super.onDestroy(); if (job?.kind == "scan") ex.shutdown(); if (isFinishing) job?.done?.complete(null) }
}

object NfcWriter {
    suspend fun write(hub: Hub, type: String, data: String, lock: Boolean, fail: (String, Need?) -> Nothing): String {
        val a = NfcAdapter.getDefaultAdapter(hub.app) ?: fail("This phone has no NFC", null); if (!a.isEnabled) fail("NFC is off", null)
        val rec = when (type) { "url" -> NdefRecord.createUri(if ("://" in data) data else "https://$data"); "app" -> NdefRecord.createApplicationRecord(Apps.resolve(hub.app, data)); "task" -> NdefRecord.createUri("flowrivo://run/${(hub.store.now.findTask(data) ?: fail("There's no task called \"$data\"", null)).id}"); else -> NdefRecord.createTextRecord("en", data) }
        val msg = if (type == "task") NdefMessage(rec, NdefRecord.createApplicationRecord(hub.app.packageName)) else NdefMessage(rec); val d = CompletableDeferred<Result<String>>()
        return coroutineScope { val ui = async { Prompts.ask(hub, Prompt.Message("Write NFC tag", "Hold a tag against the back of the phone.", listOf("Cancel"), false, ""), 60_000, fail = fail) }
            var act: Activity? = null; repeat(20) { if (act == null) { delay(100); act = hub.signals.activity as? PromptActivity } }; val h = act ?: fail("Couldn't open the writer", Need.OVERLAY)
            a.enableReaderMode(h, { t -> d.complete(runCatching { val id = t.id.joinToString("") { "%02X".format(it) }; val n = Ndef.get(t); if (n != null) { n.connect(); try { if (!n.isWritable) throw StepFailure("That tag is locked"); if (n.maxSize < msg.toByteArray().size) throw StepFailure("That tag is too small"); n.writeNdefMessage(msg); if (lock) n.makeReadOnly() } finally { n.close() } } else (NdefFormatable.get(t) ?: throw StepFailure("That tag can't be written")).let { f -> f.connect(); try { if (lock) f.formatReadOnly(msg) else f.format(msg) } finally { f.close() } }; id }) }, NfcAdapter.FLAG_READER_NFC_A or NfcAdapter.FLAG_READER_NFC_B or NfcAdapter.FLAG_READER_NFC_F or NfcAdapter.FLAG_READER_NFC_V, null)
            val r = select2(d, ui); runCatching { a.disableReaderMode(h) }; h.finish(); ui.cancel(); r?.getOrElse { fail(if (it is StepFailure) it.message!! else "The tag moved away too soon", null) } ?: fail("No tag was written", null) }
    }
    private suspend fun select2(d: CompletableDeferred<Result<String>>, ui: Deferred<Answer>): Result<String>? = kotlinx.coroutines.selects.select { d.onAwait { it }; ui.onAwait { null } }
}
