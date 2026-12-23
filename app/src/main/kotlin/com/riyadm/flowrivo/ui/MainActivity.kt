package com.riyadm.flowrivo.ui

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.nfc.NdefMessage
import android.nfc.NfcAdapter
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.fragment.app.FragmentActivity
import androidx.navigation.NavHostController
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.pages.*
import com.riyadm.flowrivo.ui.widgets.*
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val link = MutableStateFlow<String?>(null)
    private val unlocked = MutableStateFlow(false)
    override fun onCreate(b: Bundle?) {
        super.onCreate(b); enableEdgeToEdge(); val hub = Hub.get; chooseNight(this, hub.prefs.theme); if (b == null) read(intent); unlocked.value = !hub.prefs.lockApp || b?.getBoolean("open") == true
        setContent { FlowrivoTheme(hub.prefs) { Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { val ok by unlocked.collectAsState(); if (!ok) Locked { ask() } else if (com.riyadm.flowrivo.export.Exported.on) com.riyadm.flowrivo.export.ExportedApp(hub, link) else App(hub, link) } } }
        if (!unlocked.value) ask()
    }
    override fun onSaveInstanceState(o: Bundle) { super.onSaveInstanceState(o); o.putBoolean("open", unlocked.value) }
    override fun onNewIntent(i: Intent) { super.onNewIntent(i); setIntent(i); read(i) }
    override fun onStop() { super.onStop(); if (Hub.get.prefs.lockApp && !isChangingConfigurations) unlocked.value = false }
    override fun onStart() { super.onStart(); if (Hub.get.prefs.engineOn) MonitorService.start(this) }
    private fun read(i: Intent?) { i?.getStringExtra("page")?.let { link.value = it } }
    private fun ask() { val k = androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_WEAK or androidx.biometric.BiometricManager.Authenticators.DEVICE_CREDENTIAL; if (!getSystemService(android.app.KeyguardManager::class.java).isDeviceSecure) { unlocked.value = true; return }; androidx.biometric.BiometricPrompt(this, androidx.core.content.ContextCompat.getMainExecutor(this), object : androidx.biometric.BiometricPrompt.AuthenticationCallback() { override fun onAuthenticationSucceeded(r: androidx.biometric.BiometricPrompt.AuthenticationResult) { unlocked.value = true } }).authenticate(androidx.biometric.BiometricPrompt.PromptInfo.Builder().setTitle("Unlock Flowrivo").setAllowedAuthenticators(k).build()) }
    companion object { fun link(c: Context, page: String): Intent = Intent(c, MainActivity::class.java).setAction("open:$page").putExtra("page", page).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP) }
}
@Composable private fun Locked(ask: () -> Unit) = Column(Modifier.fillMaxSize(), Arrangement.Center, Alignment.CenterHorizontally) { Icon(IconArt.vector("lock"), null, Modifier.size(40.dp), MaterialTheme.colorScheme.primary); Spacer(Modifier.height(20.dp)); Button(ask) { Text("Unlock Flowrivo") } }

val LocalNav = staticCompositionLocalOf<NavHostController> { error("No nav") }
private data class Tab(val route: String, val label: String, val icon: String)
private val TABS = listOf(Tab("home", "Flows", "flow"), Tab("tasks", "Tasks", "bolt"), Tab("screens", "Screens", "widgets"), Tab("activity", "Activity", "history"), Tab("more", "More", "tune"))

@Composable private fun App(hub: Hub, link: MutableStateFlow<String?>) {
    val nav = rememberNavController(); val to by link.collectAsState(); val v by hub.prefs.version.collectAsState()
    if (!remember(v) { hub.prefs.onboarded }) return Welcome { hub.prefs.onboarded = true }
    LaunchedEffect(to) { to?.let { t -> link.value = null; runCatching { nav.navigate(t) { launchSingleTop = true } } } }
    val at by nav.currentBackStackEntryAsState(); val route = at?.destination?.route; val top = TABS.any { it.route == route }; val win = LocalWindowInfo.current.containerDpSize; val wide = win.width >= 600.dp || win.height < 480.dp && win.width > win.height
    fun go(t: Tab) = nav.navigate(t.route) { popUpTo("home") { saveState = true }; launchSingleTop = true; restoreState = true }
    CompositionLocalProvider(LocalNav provides nav) { Row(Modifier.fillMaxSize()) {
        val bars = WindowInsets.systemBars.union(WindowInsets.displayCutout); val big = if (LocalWindowInfo.current.containerDpSize.width < 400.dp) 1.1f else 1.3f
        if (wide && top) CapText(1.3f) { NavigationRail(Modifier.selectableGroup(), containerColor = MaterialTheme.colorScheme.surfaceContainerLow, windowInsets = bars.only(WindowInsetsSides.Vertical + WindowInsetsSides.Start)) { Column(Modifier.fillMaxHeight().verticalScroll(rememberScrollState()), Arrangement.spacedBy(4.dp, Alignment.CenterVertically)) { TABS.forEach { t -> NavigationRailItem(route == t.route, { go(t) }, { Icon(IconArt.vector(t.icon), null) }, label = { Text(t.label) }) } } } }
        Column(Modifier.weight(1f).consumeWindowInsets(if (wide && top) bars.only(WindowInsetsSides.Start) else WindowInsets(0))) {
            Box(Modifier.weight(1f).consumeWindowInsets(if (!wide && top) WindowInsets.navigationBars.only(WindowInsetsSides.Bottom) else WindowInsets(0))) { Routes(nav, hub) }
            if (!wide && top) CapText(big) { NavigationBar(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) { TABS.forEach { t -> NavigationBarItem(route == t.route, { go(t) }, { Icon(IconArt.vector(t.icon), null) }, label = { Text(t.label, maxLines = 1, softWrap = false) }) } } }
        }
    } }
}

@Composable private fun Routes(nav: NavHostController, hub: Hub) {
    val back: () -> Unit = { if (!nav.popBackStack()) nav.navigate("home") }; val ms = 220; val ease = CubicBezierEasing(.05f, .7f, .1f, 1f); val tabs = TABS.map { it.route }
    // A link can swap the item under an open page. Each item then starts afresh, or the ticks and half-typed words of one would land on the other.
    NavHost(nav, "home", enterTransition = { if (targetState.destination.route in tabs && initialState.destination.route in tabs) fadeIn(tween(120)) else fadeIn(tween(ms)) + slideInHorizontally(tween(ms, easing = ease)) { it / 10 } }, exitTransition = { fadeOut(tween(100)) }, popEnterTransition = { fadeIn(tween(ms)) }, popExitTransition = { if (targetState.destination.route in tabs && initialState.destination.route in tabs) fadeOut(tween(80)) else fadeOut(tween(140)) + slideOutHorizontally(tween(ms, easing = ease)) { it / 10 } }) {
        fun page(r: String, f: @Composable (String) -> Unit) = if ("{" in r) composable(r, listOf(navArgument("id") { type = NavType.StringType })) { val id = it.arguments?.getString("id").orEmpty(); key(id) { f(id) } } else composable(r) { f("") }
        page("home") { FlowsPage(hub) }; page("tasks") { TasksPage(hub) }; page("screens") { ScreensPage(hub) }; page("activity") { ActivityPage(hub) }; page("more") { MorePage(hub) }
        page("flow/{id}") { FlowEditor(hub, it, back) }; page("task/{id}") { TaskEditor(hub, it, back) }; page("run/{id}") { RunPage(hub, it.toLongOrNull() ?: 0, back) }; page("screen/{id}") { Designer(hub, it, back) }; page("history/{id}") { HistoryPage(hub, it, back) }
        page("variables") { VariablesPage(hub, back) }; page("health") { HealthPage(hub, back) }; page("settings") { SettingsPage(hub, back) }; page("recipes") { RecipesPage(hub, back) }; page("recipe/{id}") { RecipePage(hub, it, back) }; page("backups") { BackupsPage(hub, back) }; page("one") { OneActionPage(hub, back) }; page("tiles") { TilesPage(hub, back) }; page("draft") { DraftPage(hub, back) }; page("import") { ImportPage(hub, back) }; page("search") { SearchPage(hub, back) }; page("stats") { StatsPage(hub, back) }; page("remote") { RemotePage(hub, back) }; page("about") { AboutPage(back) }; page("privacy") { PrivacyPage(back) }; page("licences") { LicencesPage(back) }; page("quick") { QuickAccessPage(hub, back) }
        page("export/{id}") { ExportAppPage(hub, it, back) } // Export hook
    }
}

/** Files opened from another app go to the review page first; nothing is added until the user agrees. */
class OpenFileActivity : ComponentActivity() { override fun onCreate(b: Bundle?) { super.onCreate(b); val shared = intent.dataString?.takeIf { com.riyadm.flowrivo.system.Backups.isLink(it) }; if (shared != null) { Inbox.bytes.value = shared.toByteArray(); startActivity(MainActivity.link(this, "import")) }; val u = intent.data?.takeIf { shared == null && theirs(it) }; if (u != null) runCatching { contentResolver.openInputStream(u)!!.use { i -> Inbox.bytes.value = i.readBytes() }; startActivity(MainActivity.link(this, "import")) }.onFailure { android.widget.Toast.makeText(this, "Couldn't open that file", android.widget.Toast.LENGTH_LONG).show() }; finish() } }
/** Another app may only hand over what it can reach itself. A link to our own files would make us read them on its behalf. */
private fun Context.theirs(u: Uri): Boolean = when (u.scheme) {
    "content" -> u.authority.orEmpty().substringAfterLast('@').let { a -> a != packageName && !a.startsWith("$packageName.") }
    "file" -> runCatching { java.io.File(u.path!!).canonicalPath.let { p -> listOfNotNull(dataDir, filesDir.parentFile, getExternalFilesDir(null)?.parentFile, java.io.File("/proc")).none { p.startsWith(it.canonicalPath + "/") } && !p.startsWith("/data/data/") && !p.startsWith("/data/user") } }.getOrDefault(false)
    else -> false
}
object Inbox { val bytes = MutableStateFlow<ByteArray?>(null) }

class ShareActivity : ComponentActivity() { override fun onCreate(b: Bundle?) { super.onCreate(b); val hub = Hub.get; val i = intent; @Suppress("DEPRECATION") val files = (i.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM) ?: listOfNotNull(i.getParcelableExtra<Uri>(Intent.EXTRA_STREAM))).filter { theirs(it) }.mapNotNull { u -> runCatching { val n = contentResolver.query(u, arrayOf("_display_name"), null, null, null)?.use { if (it.moveToFirst()) it.getString(0) else null }?.substringAfterLast('/') ?: newId(); java.io.File(cacheDir, "shared/${newId()}").apply { mkdirs() }.resolve(n).also { f -> contentResolver.openInputStream(u)!!.use { s -> f.outputStream().use { s.copyTo(it) } } }.path }.getOrNull() }
    val text = i.getStringExtra(Intent.EXTRA_TEXT) ?: i.getCharSequenceExtra(Intent.EXTRA_PROCESS_TEXT)?.toString().orEmpty(); hub.signals.shares.tryEmit(mapOf("share_text" to text, "share_subject" to i.getStringExtra(Intent.EXTRA_SUBJECT).orEmpty(), "share_type" to i.type.orEmpty(), "share_app" to referrer?.host.orEmpty(), "share_files" to files.joinToString(",")) + files.mapIndexed { k, f -> "share_files${k + 1}" to f }); if (hub.store.now.flows.none { f -> f.enabled && f.trigger.leaves().any { it.type == "sys.share" } }) android.widget.Toast.makeText(this, "No flow uses \"Shared to Flowrivo\" yet", android.widget.Toast.LENGTH_LONG).show(); finish() } }
class GoActivity : ComponentActivity() { override fun onCreate(b: Bundle?) { super.onCreate(b); Hub.get.signals.secondary.tryEmit(Unit); finish() } }
class AssistActivity : ComponentActivity() { override fun onCreate(b: Bundle?) { super.onCreate(b); Hub.get.signals.assists.tryEmit(mapOf("assist_app" to "", "assist_text" to "")); finish() } }
class NfcActivity : ComponentActivity() { override fun onCreate(b: Bundle?) { super.onCreate(b); val hub = Hub.get; val i = intent; @Suppress("DEPRECATION") val t = i.getParcelableExtra<android.nfc.Tag>(NfcAdapter.EXTRA_TAG); @Suppress("DEPRECATION") val m = i.getParcelableArrayExtra(NfcAdapter.EXTRA_NDEF_MESSAGES)?.firstOrNull() as? NdefMessage; val r = m?.records?.firstOrNull()
    // Only a real tag read carries EXTRA_TAG, so a link from a web page can't pose as one.
    if (t != null) { val p = r?.toUri()?.toString() ?: r?.payload?.let { if (r.tnf == android.nfc.NdefRecord.TNF_WELL_KNOWN && r.type.contentEquals(android.nfc.NdefRecord.RTD_TEXT)) String(it, 1 + (it[0].toInt() and 63), it.size - 1 - (it[0].toInt() and 63)) else String(it) }.orEmpty(); hub.signals.nfc.tryEmit(mapOf("nfc_id" to t.id.joinToString("") { "%02X".format(it) }, "nfc_payload" to p)); if (p.startsWith("flowrivo://run/")) hub.store.now.task(p.substringAfterLast('/'))?.let { hub.runTask(it.id, source = "NFC tag") } }; finish() } }

class WidgetSetupActivity : ComponentActivity() { override fun onCreate(b: Bundle?) { super.onCreate(b); val id = intent.getIntExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, 0); setResult(RESULT_OK, Intent().putExtra(android.appwidget.AppWidgetManager.EXTRA_APPWIDGET_ID, id)); enableEdgeToEdge(); val hub = Hub.get; val l = hub.store.now.screens
    setContent { FlowrivoTheme(hub.prefs) { val scope = rememberCoroutineScope(); fun pick(s: String?) { scope.launchIt { Widgets.assign(this@WidgetSetupActivity, id, s); finish() } }; Page("Choose what to show", { finish() }) { p -> Wide(p) { androidx.compose.foundation.lazy.LazyColumn(contentPadding = pad(16.dp)) { item { ItemRow(0, l.size + 1, "My tasks", "A list you can tap", IconArt.vector("list"), { pick(null) }) }; items(l.size) { i -> ItemRow(i + 1, l.size + 1, l[i].name, if (l[i].mode == ScreenMode.WIDGET) "Widget" else "Screen", IconArt.vector("widgets"), { pick(l[i].id) }) } } } } } } } }
fun CoroutineScope.launchIt(f: suspend () -> Unit) { launch { f() } }
