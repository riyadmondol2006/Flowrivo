package com.riyadm.flowrivo.ui.widgets

import android.content.Context
import android.graphics.drawable.BitmapDrawable
import android.view.MotionEvent
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import com.riyadm.flowrivo.ui.IconArt
import com.riyadm.flowrivo.ui.LocalFlow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.osmdroid.config.Configuration
import org.osmdroid.events.MapEventsReceiver
import org.osmdroid.tileprovider.tilesource.TileSourceFactory
import org.osmdroid.util.GeoPoint
import org.osmdroid.views.CustomZoomButtonsController
import org.osmdroid.views.MapView
import org.osmdroid.views.overlay.*

@Composable fun TimeDialog(title: String, start: String, no: () -> Unit, ok: (String) -> Unit) {
    val t = start.trim().split(':', '.').mapNotNull { it.trim().toIntOrNull() }; val s = rememberTimePickerState((t.getOrNull(0) ?: 8).coerceIn(0, 23), (t.getOrNull(1) ?: 0).coerceIn(0, 59), android.text.format.DateFormat.is24HourFormat(LocalContext.current)); val cf = androidx.compose.ui.platform.LocalConfiguration.current
    // The clock face needs about 330 by 520 dp. Smaller windows start with the two number boxes.
    var type by kept { cf.screenWidthDp < 360 || cf.screenHeightDp < 520 || cf.fontScale > 1.5f }
    AlertDialog(no, title = { Text(title, style = MaterialTheme.typography.titleMedium) }, text = { Box(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), Alignment.Center) { if (type) TimeInput(s) else TimePicker(s) } }, confirmButton = { TextButton({ ok("%02d:%02d".format(s.hour, s.minute)) }) { Text("OK") } }, dismissButton = { TextButton({ type = !type }) { Text(if (type) "Use clock" else "Type it") }; TextButton(no) { Text("Cancel") } })
}

private val SWATCH = listOf("#00796B" to "Teal", "#2E7D32" to "Green", "#7CB342" to "Lime", "#FDD835" to "Yellow", "#FB8C00" to "Orange", "#E53935" to "Red", "#D81B60" to "Pink", "#8E24AA" to "Purple", "#4B57A9" to "Indigo", "#1E88E5" to "Blue", "#00ACC1" to "Cyan", "#6D4C41" to "Brown", "#FFFFFF" to "White", "#9E9E9E" to "Grey", "#424242" to "Dark grey", "#000000" to "Black")
@Composable fun ColorDialog(start: String, no: () -> Unit, ok: (String) -> Unit) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(IconArt.color(start) ?: 0xFF00796B.toInt(), it) } }; var h by kept { hsv[0] }; var s by kept { hsv[1] }; var v by kept { hsv[2] }; val c = Color.hsv(h.coerceIn(0f, 360f), s, v); val hex = "#%06X".format(c.toArgb() and 0xFFFFFF); var text by remember(hex) { mutableStateOf(hex) }
    fun set(x: String) { IconArt.color(x)?.let { FloatArray(3).also { a -> android.graphics.Color.colorToHSV(it, a) }.let { a -> h = a[0]; s = a[1]; v = a[2] } } }
    AlertDialog(no, title = { Text("Choose a colour") }, text = { Calm(); Column(Modifier.verticalScroll(rememberScrollState()), Arrangement.spacedBy(16.dp)) {
        Canvas(Modifier.semantics { contentDescription = "Shade. Drag to change it, or type the code below" }.fillMaxWidth().height(160.dp).clip(MaterialTheme.shapes.large).pointerInput(Unit) { fun at(o: Offset) { s = (o.x / size.width).coerceIn(0f, 1f); v = 1 - (o.y / size.height).coerceIn(0f, 1f) }; detectTapGestures { at(it) } }.pointerInput(Unit) { detectDragGestures { ch, _ -> s = (ch.position.x / size.width).coerceIn(0f, 1f); v = 1 - (ch.position.y / size.height).coerceIn(0f, 1f) } }) { drawRect(Brush.horizontalGradient(listOf(Color.White, Color.hsv(h.coerceIn(0f, 360f), 1f, 1f)))); drawRect(Brush.verticalGradient(listOf(Color.Transparent, Color.Black))); val p = Offset(s * size.width, (1 - v) * size.height); drawCircle(Color.White, 11.dp.toPx(), p); drawCircle(c, 8.dp.toPx(), p) }
        Slider(h, { h = it }, Modifier.semantics { contentDescription = "Hue" }, valueRange = 0f..359f); FlowRow(horizontalArrangement = Arrangement.Start) { SWATCH.forEach { (x, n) -> Box(Modifier.semantics { contentDescription = n }.clickable(role = Role.Button) { set(x) }.minimumInteractiveComponentSize().size(38.dp).clip(CircleShape).background(Color(IconArt.color(x)!!)).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape)) } }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) { Box(Modifier.size(48.dp).clip(MaterialTheme.shapes.medium).background(c)); OutlinedTextField(text, { text = it; set(it) }, Modifier.weight(1f), singleLine = true, label = { Text("Hex") }) } } }, confirmButton = { TextButton({ ok(hex) }) { Text("OK") } }, dismissButton = { TextButton(no) { Text("Cancel") } })
}

/** One app returns straight away; several collect until Done. */
@Composable fun AppPicker(start: String, multi: Boolean, back: () -> Unit, done: (String) -> Unit) {
    val c = LocalContext.current; var q by kept { "" }; var sys by kept { false }; val all by produceState<List<AppInfo>?>(null) { value = withContext(Dispatchers.IO) { Apps.all(c) } }; val on = keptList { start.split(',').map { it.trim() }.filter { it.isNotBlank() } }
    Page(if (multi) "Choose apps" else "Choose an app", back, { if (multi) TextButton({ done(on.joinToString(",")) }) { Text("Done") } }) { p -> Wide(p) { Column { SearchField(q, { q = it }, "Search apps", Modifier.padding(16.dp, 4.dp)); Row(Modifier.padding(horizontal = 16.dp)) { FilterChip(sys, { sys = !sys }, { Text("System apps") }) }
        if (all == null) Box(Modifier.fillMaxSize(), Alignment.Center) { CircularProgressIndicator() } else { val l = all!!.filter { (it.launchable || sys || it.pkg in on) && (q.isBlank() || it.label.contains(q, true) || it.pkg.contains(q, true)) }.sortedByDescending { it.pkg in start }; LazyColumn(contentPadding = pad(8.dp, 8.dp, 8.dp, 32.dp)) { items(l, { it.pkg }) { a -> Row(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.large).then(if (multi) Modifier.toggleable(a.pkg in on, role = Role.Checkbox) { if (it) on.add(a.pkg) else on.remove(a.pkg) } else Modifier.clickable(role = Role.Button) { done(a.pkg) }).padding(12.dp, 8.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { AppIcon(a.pkg); Column(Modifier.weight(1f)) { Text(a.label, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis); Text(a.pkg, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) }; if (multi) Checkbox(a.pkg in on, null) else if (a.pkg in start) Icon(Icons.Rounded.Check, "Chosen", tint = MaterialTheme.colorScheme.primary) } }; if (l.isEmpty()) item { Empty(Icons.Rounded.SearchOff, "No apps found", "Try another name, or include system apps.") } } } } } }
}

@Composable fun IconPicker(start: String, back: () -> Unit, done: (String) -> Unit) { var q by kept { "" }; Page("Choose an icon", back) { p -> Wide(p) { Column { SearchField(q, { q = it }, "Search icons", Modifier.padding(16.dp, 4.dp)); LazyVerticalGrid(GridCells.Adaptive(64.dp), contentPadding = pad(16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) { items(IconArt.all.keys.filter { q.isBlank() || it.contains(q.trim(), true) }) { k -> Box(Modifier.aspectRatio(1f).clip(MaterialTheme.shapes.large).background(if (k == start) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceContainer).clickable(role = Role.Button) { done(k) }.semantics { selected = k == start }, Alignment.Center) { Icon(IconArt.vector(k), k.replace('_', ' ')) } } } } } } }

fun setupMaps(c: Context) { Configuration.getInstance().apply { userAgentValue = "Flowrivo-Android"; osmdroidBasePath = java.io.File(c.cacheDir, "map"); osmdroidTileCache = java.io.File(c.cacheDir, "map/tiles") } }
private fun pinIcon(c: Context, col: Int) = BitmapDrawable(c.resources, IconArt.glyph("place", (44 * c.resources.displayMetrics.density).toInt(), col))

@Composable fun OsmMap(modifier: Modifier, center: Pair<Double, Double>?, zoom: Double, orders: List<String>, hold: (Pair<Double, Double>) -> Unit = {}, tap: (Pair<Double, Double>) -> Unit) {
    val col = MaterialTheme.colorScheme.error.toArgb(); val done = remember { object { var center: Pair<Double, Double>? = null; var seen = 0 } }
    AndroidView({ c -> setupMaps(c); MapView(c).apply { setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true); zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER); controller.setZoom(zoom); overlays.add(MapEventsOverlay(object : MapEventsReceiver { override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { tap(p.latitude to p.longitude); return true } override fun longPressHelper(p: GeoPoint): Boolean { hold(p.latitude to p.longitude); return true } })); setOnTouchListener { v, e -> if (e.action == MotionEvent.ACTION_DOWN) v.parent.requestDisallowInterceptTouchEvent(true); false } } }, modifier.clipToBoundsCompat(), onRelease = { it.onDetach() }) { m ->
        if (center != null && done.center != center) { done.center = center; m.controller.setCenter(GeoPoint(center.first, center.second)) }
        orders.drop(done.seen).forEach { o -> val q = o.split('|'); val at = Places.parse(q.getOrElse(1) { "" }); when (q[0]) { "to" -> at?.let { m.controller.animateTo(GeoPoint(it.first, it.second)) }; "zoom" -> m.controller.zoomTo(q.getOrNull(1)?.toDoubleOrNull() ?: 15.0); "pin" -> at?.let { m.overlays.add(Marker(m).apply { position = GeoPoint(it.first, it.second); title = q.getOrElse(2) { "" }; icon = pinIcon(m.context, col); setAnchor(.5f, 1f) }) }; "unpin" -> m.overlays.removeAll { it is Marker } }; m.invalidate() }; done.seen = orders.size
    }
}
private fun Modifier.clipToBoundsCompat() = this.clip(RoundedCornerShape(16.dp))

@Composable fun PlacePicker(start: String, radius: Int?, back: () -> Unit, done: (String, Int) -> Unit) {
    val c = LocalContext.current; val scope = rememberCoroutineScope(); var at by keptOrNull<Pair<Double, Double>> { Places.parse(start) ?: Places.last(c)?.let { it.latitude to it.longitude } }; var r by kept { (radius ?: 150).toFloat() }; var q by kept { "" }; var msg by remember { mutableStateOf("") }; var map by remember { mutableStateOf<MapView?>(null) }; val col = MaterialTheme.colorScheme.primary.toArgb()
    fun go(p: Pair<Double, Double>) { at = p; map?.controller?.animateTo(GeoPoint(p.first, p.second), 16.0, 500L) }
    Page("Choose a place", back, { TextButton({ at?.let { done("%.6f,%.6f".format(java.util.Locale.US, it.first, it.second), r.toInt()) } }, enabled = at != null) { Text("Done") } }) { pad -> Column(Modifier.padding(pad).fillMaxSize()) {
        TextField(q, { q = it }, Modifier.fillMaxWidth().padding(16.dp, 4.dp), placeholder = { Text("Search for an address") }, singleLine = true, shape = RoundedCornerShape(16.dp), leadingIcon = { Icon(Icons.Rounded.Search, null) }, keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent), keyboardActions = KeyboardActions(onSearch = { scope.launch { msg = ""; val a = withContext(Dispatchers.IO) { @Suppress("DEPRECATION") runCatching { android.location.Geocoder(c).getFromLocationName(q, 1)?.firstOrNull() }.getOrNull() }; if (a != null) go(a.latitude to a.longitude) else msg = "Nothing found for \"$q\"" } }))
        if (msg.isNotEmpty()) Text(msg, Modifier.padding(20.dp, 4.dp), color = MaterialTheme.colorScheme.error)
        Box(Modifier.weight(1f).fillMaxWidth()) { AndroidView({ x -> setupMaps(x); MapView(x).apply { map = this; setTileSource(TileSourceFactory.MAPNIK); setMultiTouchControls(true); zoomController.setVisibility(CustomZoomButtonsController.Visibility.NEVER); minZoomLevel = 3.0; controller.setZoom(if (at == null) 3.0 else 16.0); controller.setCenter(at?.let { GeoPoint(it.first, it.second) } ?: GeoPoint(20.0, 0.0)); overlays.add(MapEventsOverlay(object : MapEventsReceiver { override fun singleTapConfirmedHelper(p: GeoPoint): Boolean { at = p.latitude to p.longitude; return true } override fun longPressHelper(p: GeoPoint) = false })) } }, Modifier.fillMaxSize(), onRelease = { it.onDetach() }) { m -> m.overlays.removeAll { it is Marker || it is Polygon }; at?.let { a -> val g = GeoPoint(a.first, a.second); if (radius != null) m.overlays.add(Polygon(m).apply { points = Polygon.pointsAsCircle(g, r.toDouble()); fillPaint.color = col and 0x33FFFFFF; outlinePaint.color = col; outlinePaint.strokeWidth = 4f; setOnClickListener { _, _, _ -> false } }); m.overlays.add(Marker(m).apply { position = g; icon = pinIcon(m.context, col); setAnchor(.5f, 1f); setOnMarkerClickListener { _, _ -> true } }) }; m.invalidate() }
            SmallFloatingActionButton({ scope.launch { msg = ""; val l = runCatching { Places.fix(c) ?: Places.last(c) }.onFailure { msg = it.message.orEmpty() }.getOrNull(); if (l != null) go(l.latitude to l.longitude) } }, Modifier.align(Alignment.BottomEnd).padding(16.dp)) { Icon(Icons.Rounded.MyLocation, "Where I am") }; Text("© OpenStreetMap contributors", Modifier.align(Alignment.BottomStart).background(MaterialTheme.colorScheme.surface.copy(alpha = .8f)).padding(6.dp, 2.dp), style = MaterialTheme.typography.labelSmall) }
        if (radius != null) Column(Modifier.padding(20.dp, 12.dp).navigationBarsPadding()) { Text("Within ${if (r < 1000) "${r.toInt()} m" else "%.1f km".format(r / 1000)}", style = MaterialTheme.typography.titleMedium); Slider(kotlin.math.log10(r), { r = Math.pow(10.0, it.toDouble()).toFloat().let { v -> if (v < 1000) (v / 10).toInt() * 10f else (v / 100).toInt() * 100f }.coerceAtLeast(30f) }, valueRange = 1.5f..4.7f) }
    } }
}

/** Everything that can be inserted: this task's variables first, then globals, then built-ins. */
@Composable fun VariableSheet(locals: List<Pair<String, String>>, close: () -> Unit, pick: (String) -> Unit) {
    val hub = Hub.get; var q by kept { "" }; val g = remember { hub.globals.names().sorted() }; val f = { a: String, b: String -> q.isBlank() || a.contains(q.removePrefix("%"), true) || b.contains(q, true) }
    ModalBottomSheet(close, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) { Calm(); Column(Modifier.fillMaxHeight(.92f)) { SearchField(q, { q = it }, "Search variables", Modifier.padding(16.dp, 4.dp)); LazyColumn(contentPadding = pad(16.dp, 4.dp, 16.dp, 32.dp)) {
        fun sec(t: String, l: List<Triple<String, String, String>>) { if (l.isEmpty()) return; item(t) { Heading(t) }; itemsIndexed(l) { i, (n, d, v) -> BlockRow(i, l.size, { pick("%$n"); close() }) { Column(Modifier.weight(1f)) { Text("%$n", style = MaterialTheme.typography.titleMedium, color = LocalFlow.current.doInk); if (d.isNotBlank()) Text(d, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }; if (v.isNotBlank()) Text(v.take(24), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1) } } }
        sec("From this task", locals.filter { f(it.first, it.second) }.map { Triple(it.first, it.second, "") }); sec("Yours", g.filter { f(it, "") }.map { Triple(it, "", if (it.endsWith("()")) "list" else hub.globals.get(it).orEmpty()) }); hub.builtins.all.groupBy { it.group }.forEach { (k, l) -> sec(k, l.filter { f(it.name, it.label) }.map { Triple(it.name, it.label, "") }) }
        if (q.isNotBlank() && VAR_NAME.matches(cleanName(q))) item { Spacer(Modifier.height(16.dp)); FilledTonalButton({ pick("%" + cleanName(q)); close() }, Modifier.fillMaxWidth()) { Text("Use new variable %${cleanName(q)}") } }
    } } }
}
