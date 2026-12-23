package com.riyadm.flowrivo.ui.pages

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.riyadm.flowrivo.ui.widgets.*

private fun text(c: android.content.Context, asset: String) = runCatching { c.assets.open(asset).use { String(it.readBytes()) } }.getOrDefault("")

/** What stays on the phone and what doesn't. The same words are in docs/PRIVACY.md. */
@Composable fun PrivacyPage(back: () -> Unit) {
    val c = LocalContext.current; val parts = remember { text(c, "privacy.txt").trim().split("\n\n") }
    Page("Privacy", back) { p -> Wide(p) { SelectionContainer { Column(Modifier.verticalScroll(rememberScrollState()).padding(pad(24.dp)), Arrangement.spacedBy(16.dp)) {
        parts.forEachIndexed { i, t -> val head = t.substringBefore('\n'); if (i == 0) Text(t, style = MaterialTheme.typography.bodyLarge) else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) { Text(head, style = MaterialTheme.typography.titleMedium); t.lines().drop(1).forEach { l -> Text(if (l.startsWith("- ")) "•  " + l.drop(2) else l, color = MaterialTheme.colorScheme.onSurfaceVariant) } } }
    } } } }
}

private class Part(val name: String, val terms: String, val file: String)
private val PARTS = listOf(
    Part("AndroidX and Jetpack Compose", "Apache License 2.0", "apache-2.0"), Part("Kotlin, coroutines and serialization", "Apache License 2.0", "apache-2.0"), Part("OkHttp and Okio", "Apache License 2.0", "apache-2.0"), Part("Coil", "Apache License 2.0", "apache-2.0"), Part("ZXing", "Apache License 2.0", "apache-2.0"), Part("osmdroid", "Apache License 2.0. Maps © OpenStreetMap contributors", "apache-2.0"),
    Part("BeanShell", "Apache License 2.0", "apache-2.0"), Part("dadb", "Apache License 2.0", "apache-2.0"), Part("apksig", "Apache License 2.0", "apache-2.0"), Part("Reorderable", "Apache License 2.0", "apache-2.0"), Part("Shizuku API", "MIT License", "shizuku-mit"), Part("jsoup", "MIT License", "jsoup-mit"), Part("Onest typeface", "SIL Open Font License 1.1", "onest-ofl"),
)

/** The work of others that Flowrivo is built with, each with its full terms. */
@Composable fun LicencesPage(back: () -> Unit) {
    val c = LocalContext.current; var open by remember { mutableStateOf<Part?>(null) }
    Page("Open source licences", back) { p -> Wide(p) { LazyColumn(contentPadding = pad(16.dp)) { items(PARTS.size) { i -> val x = PARTS[i]; ItemRow(i, PARTS.size, x.name, x.terms, null, { open = x }) } } } }
    open?.let { x -> FullDialog({ open = null }) { Page(x.name, { open = null }) { p -> Wide(p) { SelectionContainer { Text(remember(x) { text(c, "licences/${x.file}.txt") }, Modifier.verticalScroll(rememberScrollState()).padding(pad(20.dp)), style = MaterialTheme.typography.bodySmall) } } } } }
}
