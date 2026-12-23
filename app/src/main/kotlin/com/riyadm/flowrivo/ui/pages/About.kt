package com.riyadm.flowrivo.ui.pages

import android.content.Context
import android.content.Intent
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import com.riyadm.flowrivo.BuildConfig
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.screens.Elements
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.*
import com.riyadm.flowrivo.ui.widgets.*

@Composable fun AboutPage(hub: Hub, back: () -> Unit) {
    val c = LocalContext.current; val nav = LocalNav.current
    Page("About", back) { p -> Wide(p) { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(16.dp, 8.dp, 16.dp, 40.dp))) {
        Row(Modifier.padding(4.dp, 8.dp), Arrangement.spacedBy(16.dp), Alignment.CenterVertically) {
            Box(Modifier.size(72.dp).clip(MaterialTheme.shapes.extraLarge), Alignment.Center) { Image(painterResource(R.drawable.ic_launcher_background), null, Modifier.requiredSize(110.dp)); Image(painterResource(R.drawable.ic_launcher_foreground), null, Modifier.requiredSize(110.dp)) }
            Column { Text("Flowrivo", style = MaterialTheme.typography.headlineMedium); Text("Version ${BuildConfig.VERSION_NAME}", style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Text("Automation for Android. Tell it when something should happen, what to do, and what to put back after. ${com.riyadm.flowrivo.actions.AllActions.registry.all.size} actions, ${hub.triggers.all.size} triggers and ${Elements.all.size} kinds of screen elements, free and without ads or an account.", Modifier.padding(4.dp, 8.dp), style = MaterialTheme.typography.bodyLarge)
        if (Updates.possible) { Heading("Updates"); UpdateCard(hub) }
        Heading("Flowrivo on GitHub")
        fun web(to: String) = open(c, Updates.HOME + to)
        val out: @Composable RowScope.() -> Unit = { Icon(Icons.AutoMirrored.Rounded.OpenInNew, null, Modifier.size(20.dp), MaterialTheme.colorScheme.onSurfaceVariant) }
        ItemRow(0, 4, "Source code", "Read it, or build it yourself", Icons.Rounded.Code, { web("") }, end = out)
        ItemRow(1, 4, "All versions", "What changed, and older downloads", Icons.Rounded.History, { web("/releases") }, end = out)
        ItemRow(2, 4, "Report a problem", "Or ask for something that's missing", Icons.Rounded.BugReport, { web("/issues/new/choose") }, end = out)
        ItemRow(3, 4, "Tell a friend", "Share a link to Flowrivo", Icons.Rounded.Share, { runCatching { c.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, "Flowrivo, a free automation app for Android: ${Updates.HOME}"), null)) } })
        Heading("Good to know")
        ItemRow(0, 2, "Privacy", "What stays on this phone, and what doesn't", Icons.Rounded.Lock, { nav.navigate("privacy") }); ItemRow(1, 2, "Open source licences", "What Flowrivo is built with", Icons.Rounded.Description, { nav.navigate("licences") })
        Column(Modifier.padding(4.dp, 24.dp, 4.dp, 0.dp), Arrangement.spacedBy(8.dp)) { Text("Made by riyadmondol2006", style = MaterialTheme.typography.titleMedium)
            Text("Flowrivo is open source under the Apache License 2.0. It's an independent app: Tasker is a trademark of its owner, and is mentioned only to say which files can be imported.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
    } } }
}

private fun open(c: Context, url: String) { runCatching { c.startActivity(Intent(Intent.ACTION_VIEW, url.toUri()).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
private fun mb(n: Long) = "%.1f MB".format(n / 1_000_000.0)

@Composable private fun UpdateCard(hub: Hub) {
    val s by Updates.state.collectAsState(); val v by hub.prefs.version.collectAsState(); val c = LocalContext.current; val back = rememberResumeTick()
    Column(Modifier.fillMaxWidth().clip(blockShape(0, 2)).background(if (s is Updates.Found || s is Updates.Ready) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer).padding(16.dp).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(12.dp)) {
        @Composable fun head(t: String, sub: String = "") = Column(verticalArrangement = Arrangement.spacedBy(2.dp)) { Text(t, style = MaterialTheme.typography.titleLarge); if (sub.isNotEmpty()) Text(sub, style = MaterialTheme.typography.bodyMedium) }
        @Composable fun news(r: Release) { if (r.notes.isNotEmpty()) { var all by kept { false }; val l = r.notes.lines(); Text((if (all) l else l.take(6)).joinToString("\n"), style = MaterialTheme.typography.bodyMedium); if (l.size > 6) TextButton({ all = !all }) { Text(if (all) "Show less" else "Show everything") } } }
        val last = remember(v) { hub.prefs.updateLast }
        when (val x = s) {
            Updates.Idle -> { head(if (last > 0) "You have the newest version" else "Is there a newer version?", if (last > 0) "Checked ${ago(last)}" else ""); FilledTonalButton({ Updates.check(hub) }) { Text(if (last > 0) "Check again" else "Check for updates") } }
            Updates.Checking -> { head("Asking GitHub"); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            is Updates.Found -> { head("Flowrivo ${x.release.version} is out", if (x.release.size > 0) mb(x.release.size) else ""); news(x.release); Button({ Updates.fetch(hub, x.release) }) { Icon(Icons.Rounded.Download, null, Modifier.size(18.dp)); Spacer(Modifier.width(8.dp)); Text("Download and install") } }
            is Updates.Loading -> { val all = x.release.size; head("Downloading ${x.release.version}", if (all > 0) "${mb(x.done)} of ${mb(all)}" else mb(x.done)); if (all > 0) LinearProgressIndicator({ (x.done.toFloat() / all).coerceIn(0f, 1f) }, Modifier.fillMaxWidth()) else LinearProgressIndicator(Modifier.fillMaxWidth()); TextButton({ Updates.cancel() }) { Text("Cancel") } }
            is Updates.Ready -> { val may = remember(back) { Updates.allowed(c) }; head("Flowrivo ${x.release.version} is ready", if (may) "Flowrivo closes for a moment. Your flows carry on right after." else "Android first asks whether Flowrivo may install apps. Switch it on, then come back here."); if (may) Button({ Updates.install(hub, x) }) { Text("Install") } else Button({ Updates.askLeave(c) }) { Text("Open the setting") } }
            is Updates.Installing -> { head("Installing ${x.release.version}", "Android may ask you to confirm. Flowrivo closes when it's done, and your flows carry on right after."); LinearProgressIndicator(Modifier.fillMaxWidth()) }
            is Updates.Failed -> { head("That didn't work", x.why); Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { FilledTonalButton({ x.release?.let { Updates.fetch(hub, it) } ?: Updates.check(hub) }) { Text("Try again") }; TextButton({ open(c, Updates.HOME + "/releases/latest") }) { Text("Open the download page") } } }
        }
    }
    Spacer(Modifier.height(2.dp)); SwitchRow(1, 2, "Look for updates every day", "Asks GitHub and tells you about a new version", null, remember(v) { hub.prefs.updateCheck }) { hub.prefs.updateCheck = it }
}
