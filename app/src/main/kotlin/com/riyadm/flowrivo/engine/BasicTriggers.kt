package com.riyadm.flowrivo.engine

import android.Manifest
import android.app.AlarmManager
import android.bluetooth.*
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanResult
import android.content.*
import android.net.*
import android.net.wifi.WifiInfo
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.BatteryManager
import android.os.Build
import android.os.PowerManager
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.net.HttpHub
import com.riyadm.flowrivo.net.Mqtt
import com.riyadm.flowrivo.system.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import java.time.*
import java.time.temporal.ChronoUnit

internal fun clock(s: String): LocalTime? = s.trim().toLongOrNull()?.takeIf { it > 100_000_000 }?.let { java.time.Instant.ofEpochSecond(it).atZone(java.time.ZoneId.systemDefault()).toLocalTime().withSecond(0) } ?: s.trim().replace('.', ':').split(':').let { p -> runCatching { LocalTime.of(p[0].trim().toInt(), p.getOrNull(1)?.trim()?.toInt() ?: 0) }.getOrNull() }
internal fun ints(s: String) = s.split(',', ' ').mapNotNull { it.trim().toIntOrNull() }.toSet()
private fun ZonedDateTime.ms() = toInstant().toEpochMilli()
private fun Long.clock(): LocalTime = Instant.ofEpochMilli(this).atZone(ZoneId.systemDefault()).toLocalTime().truncatedTo(ChronoUnit.MINUTES)

internal const val NOTES = "Flowrivo can't read notifications yet"
internal const val ALWAYS = "Allow location all the time. Flowrivo can't see where you are while it's in the background"

object TimeTriggers {
    val all = triggers(TriggerCategory.TIME) {
        event("time.at", "Time", "At a set time, on the days you choose", needs = setOf(Need.EXACT_ALARMS), keywords = "clock alarm schedule daily", form = { text("at", "Time", "08:00", true, type = FieldType.TIME, hint = "Several: 08:00, 13:30"); text("days", "Days", "", type = FieldType.DAYS) }) {
            val times = str("at").split(',').mapNotNull(::clock); if (times.isEmpty()) fail("\"${str("at")}\" isn't a time")
            val days = ints(str("days"))
            flow { while (true) { val next = times.minOf { Dates.next(it, days, ZonedDateTime.now()) }; emit(hit("time" to hub.alarms.until("at.${leaf.id}", next.ms()).clock())); delay(1500) } }
        }
        state("time.between", "Between times", "True from one time until another, across midnight too", needs = setOf(Need.EXACT_ALARMS), keywords = "range hours night", form = { text("from", "From", "22:00", true, type = FieldType.TIME); text("to", "To", "07:00", true, type = FieldType.TIME) }) {
            val a = clock(str("from")) ?: fail("\"${str("from")}\" isn't a time"); val b = clock(str("to")) ?: fail("\"${str("to")}\" isn't a time")
            flow { while (true) { val n = ZonedDateTime.now(); val t = n.toLocalTime(); emit(on(if (a <= b) t >= a && t < b else t >= a || t < b)); hub.alarms.until("between.${leaf.id}", minOf(Dates.next(a, emptySet(), n), Dates.next(b, emptySet(), n)).ms()); delay(1200) } }
        }
        event("time.every", "Repeat every", "Again and again, at a steady pace", needs = setOf(Need.EXACT_ALARMS), keywords = "interval minutes hours", form = { number("every", "Every", 15, 1, required = true); choice("unit", "Unit", "minutes" to "Minutes", "hours" to "Hours"); text("from", "Only from", "", type = FieldType.TIME, advanced = true); text("to", "Only until", "", type = FieldType.TIME, advanced = true) }) {
            val step = (int("every") ?: 15).coerceAtLeast(1) * if (str("unit") == "hours") 60L else 1L; val a = clock(str("from")); val b = clock(str("to"))
            // Counted from midnight, so every 15 minutes means :00, :15, :30 and :45.
            flow { while (true) { val n = ZonedDateTime.now(); val mid = n.toLocalDate().atStartOfDay(n.zone); val next = mid.plusMinutes((ChronoUnit.MINUTES.between(mid, n) / step + 1) * step); val t = hub.alarms.until("every.${leaf.id}", next.ms()).clock(); if (a == null || b == null || (if (a <= b) t in a..b else t >= a || t <= b)) emit(hit("time" to t)); delay(1200) } }
        }
        state("time.day", "Day", "On certain weekdays, dates or months", keywords = "weekday weekend month date", form = { text("days", "Days", "1,2,3,4,5", type = FieldType.DAYS); text("dates", "Dates", hint = "1,15,last", advanced = true); text("months", "Months", hint = "1 to 12", advanced = true) }) {
            val d = ints(str("days")); val m = ints(str("months")); val dates = str("dates").split(',').map { it.trim().lowercase() }.filter { it.isNotEmpty() }
            flow { while (true) { val n = ZonedDateTime.now(); emit(on((d.isEmpty() || n.dayOfWeek.value in d) && (m.isEmpty() || n.monthValue in m) && (dates.isEmpty() || "${n.dayOfMonth}" in dates || ("last" in dates && n.dayOfMonth == n.toLocalDate().lengthOfMonth())))); hub.alarms.until("day.${leaf.id}", n.toLocalDate().plusDays(1).atStartOfDay(n.zone).ms()); delay(1200) } }
        }
        event("time.sun", "Sunrise or sunset", "Follows the sun where you are", needs = setOf(Need.EXACT_ALARMS, Need.LOCATION), keywords = "dawn dusk golden hour", form = { choice("event", "At", "sunrise" to "Sunrise", "sunset" to "Sunset", "dawn" to "First light", "dusk" to "Last light"); number("offset", "Minutes after", 0, -720, 720, hint = "Use a minus for before"); text("place", "Place", type = FieldType.PLACE, advanced = true, hint = "Your last location if empty") }) {
            flow { while (true) { val p = Places.parse(str("place")) ?: Places.last(ctx)?.let { it.latitude to it.longitude } ?: fail("Your location isn't known yet. Choose a place instead", Need.LOCATION); val n = ZonedDateTime.now()
                val next = (0L..366L).firstNotNullOfOrNull { d -> Sun.at(p.first, p.second, n.toLocalDate().plusDays(d), str("event"), n.zone)?.plusMinutes((int("offset") ?: 0).toLong())?.takeIf { it.isAfter(n) } } ?: fail("The sun doesn't do that here this year")
                emit(hit("time" to hub.alarms.until("sun.${leaf.id}", next.ms()).clock())); delay(1500) } }
        }
        event("time.tick", "Tick", "Every few seconds while Flowrivo runs", 2095, keywords = "seconds interval", note = "Uses battery. Prefer Repeat every when a minute is precise enough", form = { number("ms", "Every, milliseconds", 5000, 1000, legacy = 1) }) { flow { val ms = (int("ms") ?: 5000).coerceAtLeast(1000).toLong(); while (true) { delay(ms); emit(hit()) } } }
        event("time.date_changed", "New day", "At midnight, or when the date changes", 300) { ctx.broadcasts(Intent.ACTION_DATE_CHANGED).map { hit() } }
        event("time.set", "Clock changed", "Someone or something set the clock", 302) { ctx.broadcasts(Intent.ACTION_TIME_CHANGED).map { hit() } }
        event("time.zone", "Time zone changed", "You crossed into another time zone", 304, keywords = "travel") { ctx.broadcasts(Intent.ACTION_TIMEZONE_CHANGED).map { hit("zone" to ZoneId.systemDefault().id) } }
        event("time.alarm_changed", "Next alarm changed", "An alarm was set, moved or removed", 2084, form = { text("app", "Set by app", legacy = 1, type = FieldType.APP, advanced = true); out("alarm_clock", "Time"); out("alarm_time", "Next alarm, seconds since 1970"); out("alarm_app", "App that set it") }) {
            ctx.broadcasts(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED).map { val a = ctx.getSystemService(AlarmManager::class.java).nextAlarmClock; hit("alarm_time" to a?.triggerTime?.div(1000), "alarm_clock" to a?.let { Instant.ofEpochMilli(it.triggerTime).atZone(ZoneId.systemDefault()).toLocalTime() }, "alarm_app" to a?.showIntent?.creatorPackage) }.filter { Apps.matches(ctx, str("app"), it.vars["alarm_app"].orEmpty()) }
        }
        event("time.alarm_ringing", "Alarm rings", "An alarm clock starts ringing", 305, needs = setOf(Need.NOTIFICATION_ACCESS), form = { app(required = false); text("label", "Label", legacy = 0, hint = "*Work*") }) { must(Need.NOTIFICATION_ACCESS, NOTES); hub.signals.notes.filter { it.kind == NoteEvent.Kind.POSTED && it.category == "alarm" && it.isNew && (accepts("label", it.title) || accepts("label", it.text)) && Apps.matches(ctx, str("app"), it.pkg) }.map { Signal.Event(it.vars()) } }
        event("time.alarm_done", "Alarm stopped", "A ringing alarm was dismissed", 306, needs = setOf(Need.NOTIFICATION_ACCESS), form = { app(required = false) }) { must(Need.NOTIFICATION_ACCESS, NOTES); hub.signals.notes.filter { it.kind == NoteEvent.Kind.REMOVED && it.category == "alarm" && Apps.matches(ctx, str("app"), it.pkg) }.map { Signal.Event(it.vars()) } }
        state("time.before_alarm", "Before my alarm", "True for a while before the next alarm rings", keywords = "wake up morning lights", form = { number("minutes", "Minutes before", 30, 1, required = true) }) {
            merge(flowOf(Unit), ctx.broadcasts(AlarmManager.ACTION_NEXT_ALARM_CLOCK_CHANGED).map { }).flatMapLatest { flow {
                val at = ctx.getSystemService(AlarmManager::class.java).nextAlarmClock?.triggerTime; val lead = (int("minutes") ?: 30) * 60_000L
                if (at == null) { emit(on(false)); return@flow }
                if (System.currentTimeMillis() < at - lead) { emit(on(false)); hub.alarms.until("pre.${leaf.id}", at - lead) }
                emit(on(true, mapOf("alarm_time" to "${at / 1000}"))); hub.alarms.until("pre2.${leaf.id}", at); emit(on(false))
            } }
        }
    }
}

object PlaceTriggers {
    val all = triggers(TriggerCategory.PLACE) {
        state("place.near", "At a place", "Within a distance of somewhere on the map", needs = setOf(Need.LOCATION, Need.BACKGROUND_LOCATION), keywords = "gps geofence home work arrive leave", form = { text("place", "Place", required = true, type = FieldType.PLACE); number("radius", "Within", 150, 30, unit = "m"); choice("source", "Find it with", "any" to "Whatever works best", "gps" to "GPS", "network" to "Networks nearby", advanced = true); out("distance", "Distance, metres") }) {
            val at = Places.parse(str("place")) ?: fail("Choose a place on the map"); Places.need(ctx); must(Need.BACKGROUND_LOCATION, ALWAYS); val r = (int("radius") ?: 150).toFloat(); var inside: Boolean? = null
            Places.updates(ctx, hub.prefs.locationSec.coerceAtLeast(15) * 1000L, source = str("source")).mapNotNull { l ->
                val d = Places.metres(at, l.latitude to l.longitude)
                // Ignore vague fixes, and need a little extra distance to leave, so the edge doesn't flicker.
                if (l.accuracy > maxOf(r * 1.5f, 200f)) null else (if (inside == true) d < r * 1.15f + l.accuracy / 2 else d < r).also { inside = it }.let { on(it, mapOf("distance" to d.toInt().toString())) }
            }.distinctUntilChangedBy { (it as Signal.State).on }
        }
        state("place.cell", "Near a mobile tower", "A battery-friendly way to know roughly where you are", 7, needs = setOf(Need.LOCATION), keywords = "cell tower", form = { text("cells", "Towers", required = true, hint = "LTE:1234, NR:*", legacy = 0); text("ignore", "Ignore", legacy = 1, advanced = true) }) {
            Places.need(ctx)
            paced("cell", hub.prefs.cellCheckSec.coerceAtLeast(20)) { val c = Cells.current(ctx).filterNot { x -> str("ignore").split(',', '/').any { it.isNotBlank() && Matching.matches(it.trim(), x) } }; on(c.any { x -> str("cells").split(',', '/').any { it.isNotBlank() && Matching.matches(it.trim().substringBefore(" "), x) } }, mapOf("cell" to c.joinToString(","))) }
        }
        event("place.moved", "Moved", "You've travelled a set distance", needs = setOf(Need.LOCATION, Need.BACKGROUND_LOCATION), keywords = "distance travel", form = { number("metres", "Distance", 500, 50, unit = "m"); out("location", "Where you are") }) {
            Places.need(ctx); must(Need.BACKGROUND_LOCATION, ALWAYS); var from: Pair<Double, Double>? = null
            Places.updates(ctx, hub.prefs.locationSec.coerceAtLeast(15) * 1000L).mapNotNull { l -> val p = l.latitude to l.longitude; val a = from; if (a == null) { from = p; null } else Places.metres(a, p).let { d -> if (d >= (int("metres") ?: 500)) { from = p; hit("location" to "${p.first},${p.second}", "distance" to d.toInt()) } else null } }
        }
    }
}

object PowerTriggers {
    private fun Context.battery() = merge(flowOf(sticky(Intent.ACTION_BATTERY_CHANGED)).filterNotNull(), broadcasts(Intent.ACTION_BATTERY_CHANGED))
    private fun Intent.level() = getIntExtra("level", 0) * 100 / getIntExtra("scale", 100).coerceAtLeast(1)
    val all = triggers(TriggerCategory.POWER) {
        state("power.plugged", "Charging", "Plugged in or on a wireless charger", 10, keywords = "power cable usb wireless", form = { choice("source", "Source", "any" to "Any", "ac" to "Wall charger", "usb" to "USB", "wireless" to "Wireless", "other" to "Other", legacy = 0); out("source", "Power source") }) {
            ctx.battery().map { val p = it.getIntExtra("plugged", 0); val s = when (p) { 0 -> ""; 1 -> "ac"; 2 -> "usb"; 4 -> "wireless"; else -> "other" }; on(p != 0 && (str("source") == "any" || str("source") == s), mapOf("source" to s)) }.distinctUntilChanged()
        }
        state("power.level", "Battery level", "The battery is within a range", 140, keywords = "percent low", form = { slider("from", "From", 0, 0, 100, "%", legacy = 0); slider("to", "To", 20, 0, 100, "%", legacy = 1); out("level", "Battery level") }) { ctx.battery().map { it.level() }.distinctUntilChanged().map { on(it in (int("from") ?: 0)..(int("to") ?: 100), mapOf("level" to "$it")) }.distinctUntilChangedBy { (it as Signal.State).on } }
        state("power.temp", "Battery temperature", "The battery is warm or cold", 141, form = { number("from", "From", 40, -30, unit = "°C", legacy = 0); number("to", "To", 100, unit = "°C", legacy = 1) }) { ctx.battery().map { it.getIntExtra("temperature", 0) / 10 }.distinctUntilChanged().map { on(it in (int("from") ?: 0)..(int("to") ?: 100), mapOf("temperature" to "$it")) }.distinctUntilChangedBy { (it as Signal.State).on } }
        state("power.saver", "Battery Saver", "Battery Saver is on", 14, form = { switch("enabled", "On", true, legacy = 0) }) { val pm = ctx.getSystemService(PowerManager::class.java); merge(flowOf(Unit), ctx.broadcasts(PowerManager.ACTION_POWER_SAVE_MODE_CHANGED).map { }).map { pm.isPowerSaveMode == bool("enabled") }.states() }
        state("power.idle", "Phone idle", "Android has put the phone into deep sleep", 16, keywords = "doze") { val pm = ctx.getSystemService(PowerManager::class.java); merge(flowOf(Unit), ctx.broadcasts(PowerManager.ACTION_DEVICE_IDLE_MODE_CHANGED).map { }).map { pm.isDeviceIdleMode }.states() }
        event("power.changed", "Battery changed", "Every time the level moves", 203, form = { out("level", "Battery level") }) { ctx.battery().map { it.level() }.distinctUntilChanged().drop(1).map { hit("level" to it) } }
        event("power.full", "Battery full", "Charging has finished", 205) { ctx.battery().map { it.getIntExtra("status", 0) == BatteryManager.BATTERY_STATUS_FULL || it.level() == 100 }.distinctUntilChanged().drop(1).filter { it }.map { hit() } }
        event("power.hot", "Battery overheating", "Android reports the battery is too hot", 206) { ctx.battery().map { it.getIntExtra("health", 0) == BatteryManager.BATTERY_HEALTH_OVERHEAT }.distinctUntilChanged().filter { it }.map { hit() } }
    }
}

object NetTriggers {
    private fun Context.cm() = getSystemService(ConnectivityManager::class.java)
    private class Link(val caps: NetworkCapabilities?, val props: LinkProperties?)
    /** Follows networks of one transport; null while there is none. */
    private fun Context.network(transport: Int, build: NetworkRequest.Builder.() -> Unit = {}): Flow<Link?> = callbackFlow {
        val up = LinkedHashMap<Network, Link>()
        fun send() { trySend(up.values.lastOrNull()) }
        val cb = object {
            fun caps(n: Network, c: NetworkCapabilities) { up[n] = Link(c, up[n]?.props); send() }
            fun props(n: Network, p: LinkProperties) { up[n] = Link(up[n]?.caps, p); send() }
            fun lost(n: Network) { up.remove(n); send() }
        }
        val real = if (Build.VERSION.SDK_INT >= 31) object : ConnectivityManager.NetworkCallback(FLAG_INCLUDE_LOCATION_INFO) { override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = cb.caps(n, c)
 override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) = cb.props(n, p)
 override fun onLost(n: Network) = cb.lost(n) }
        else object : ConnectivityManager.NetworkCallback() { override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) = cb.caps(n, c)
 override fun onLinkPropertiesChanged(n: Network, p: LinkProperties) = cb.props(n, p)
 override fun onLost(n: Network) = cb.lost(n) }
        trySend(null)
        cm().registerNetworkCallback(NetworkRequest.Builder().apply { if (transport == NetworkCapabilities.TRANSPORT_VPN) removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN) }.addTransportType(transport).apply(build).build(), real)
        awaitClose { runCatching { cm().unregisterNetworkCallback(real) } }
    }.debounce(400)
    private fun Context.wifiInfo(l: Link?): WifiInfo? { l?.caps ?: return null; if (Build.VERSION.SDK_INT >= 31) (l.caps.transportInfo as? WifiInfo)?.let { return it }; @Suppress("DEPRECATION") return getSystemService(WifiManager::class.java).connectionInfo }
    private fun ssid(i: WifiInfo?) = i?.ssid?.trim('"')?.takeIf { it != "<unknown ssid>" }.orEmpty()
    private fun Context.bt() = getSystemService(BluetoothManager::class.java).adapter
    private fun TriggerScope.needBt() { if (Build.VERSION.SDK_INT >= 31 && !ctx.has(Manifest.permission.BLUETOOTH_CONNECT)) fail("Flowrivo can't see Bluetooth devices yet", Need.BLUETOOTH) }
    @Suppress("DEPRECATION") private fun Intent.device(): BluetoothDevice? = getParcelableExtra(BluetoothDevice.EXTRA_DEVICE)
    @android.annotation.SuppressLint("MissingPermission") private fun BluetoothDevice.label() = (if (Build.VERSION.SDK_INT >= 30) alias else name) ?: name ?: address

    @android.annotation.SuppressLint("MissingPermission")
    private fun Context.connected(): Flow<Map<String, String>> = channelFlow {
        val now = LinkedHashMap<String, String>()
        val proxies = listOf(BluetoothProfile.HEADSET, BluetoothProfile.A2DP).mapNotNull { p -> var proxy: BluetoothProfile? = null
            val l = object : BluetoothProfile.ServiceListener { override fun onServiceConnected(x: Int, b: BluetoothProfile) { proxy = b; runCatching { b.connectedDevices.forEach { d -> now[d.address] = d.label() } }; trySend(now.toMap()) } override fun onServiceDisconnected(x: Int) {} }
            if (bt()?.getProfileProxy(this@connected, l, p) == true) ({ proxy?.let { bt()?.closeProfileProxy(p, it) } }) else null }
        runCatching { getSystemService(BluetoothManager::class.java).getConnectedDevices(BluetoothProfile.GATT).forEach { now[it.address] = it.label() } }
        send(now.toMap())
        try { broadcasts(BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothAdapter.ACTION_STATE_CHANGED).collect { i ->
            when (i.action) { BluetoothDevice.ACTION_ACL_CONNECTED -> i.device()?.let { now[it.address] = it.label() }; BluetoothDevice.ACTION_ACL_DISCONNECTED -> i.device()?.let { now.remove(it.address) }; else -> if (i.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0) == BluetoothAdapter.STATE_OFF) now.clear() }
            send(now.toMap())
        } } finally { proxies.forEach { it() } }
    }

    @android.annotation.SuppressLint("MissingPermission")
    private fun TriggerScope.nearby(): Flow<Signal> = channelFlow {
        val gone = (int("lost") ?: 60) * 1000L; val least = int("rssi") ?: -90; val want = str("uuid").replace("-", "").lowercase(); val pm = ctx.getSystemService(PowerManager::class.java)
        // How the device was last noticed decides what its silence means: low energy ones call out all the time, classic ones answer once per look.
        var seen = 0L; var called = false; var looks = 0; var look = 0; var deaf = 0L; var vars = emptyMap<String, String>()
        fun spot(d: BluetoothDevice, name: String, rssi: Int, le: Boolean) {
            if (rssi < least || !accepts("name", name) || !accepts("address", d.address) || !bool("unpaired") && d.bondState != BluetoothDevice.BOND_BONDED) return
            seen = android.os.SystemClock.elapsedRealtime(); called = le; look = looks; vars = mapOf("bt_name" to name, "bt_address" to d.address, "bt_rssi" to "$rssi"); trySend(on(true, vars))
        }
        send(on(false))
        val sc = ctx.bt()?.bluetoothLeScanner; val cb = object : ScanCallback() { override fun onScanResult(t: Int, r: ScanResult) {
            val hex = if (want.isEmpty()) "" else r.scanRecord?.bytes?.joinToString("") { "%02x".format(it) }.orEmpty()
            if (want.isEmpty() || want in hex || r.scanRecord?.serviceUuids.orEmpty().any { want in it.toString().replace("-", "") }) spot(r.device, r.scanRecord?.deviceName.orEmpty(), r.rssi, true)
        } }
        // With the screen off, Android only passes on what a filter asks for by address. Without one it goes quiet, which says nothing about the device.
        val one = str("address").trim().uppercase().takeIf(BluetoothAdapter::checkBluetoothAddress)?.let { listOf(android.bluetooth.le.ScanFilter.Builder().setDeviceAddress(it).build()) }
        if (bool("le")) sc?.startScan(one, android.bluetooth.le.ScanSettings.Builder().setScanMode(android.bluetooth.le.ScanSettings.SCAN_MODE_LOW_POWER).build(), cb)
        // Classic devices only answer when asked, and asking takes the radio for twelve seconds, so it happens now and then.
        if (bool("classic") && want.isEmpty()) { launch { ctx.broadcasts(BluetoothDevice.ACTION_FOUND).collect { i -> i.device()?.let { spot(it, i.getStringExtra(BluetoothDevice.EXTRA_NAME) ?: it.name.orEmpty(), i.getShortExtra(BluetoothDevice.EXTRA_RSSI, 0).toInt(), false) } } }; launch { while (true) { looks++; ctx.bt()?.startDiscovery(); rest("bt", hub.prefs.btScanSec.coerceAtLeast(30)) } } }
        try { while (true) { delay(5000); val now = android.os.SystemClock.elapsedRealtime(); if (one == null && !pm.isInteractive) deaf = now; if (seen > 0 && now - (if (called) maxOf(seen, deaf) else seen) > gone && (called || looks - look >= 2)) { seen = 0; send(on(false, vars)) } } } finally { runCatching { sc?.stopScan(cb) }; if (bool("classic")) runCatching { ctx.bt()?.cancelDiscovery() } }
    }

    val all = triggers(TriggerCategory.NET) {
        state("net.wifi", "Wi-Fi connected", "On any network, or a particular one", 160, needs = setOf(Need.LOCATION), keywords = "ssid home wireless", form = { text("ssid", "Network name", hint = "Any if empty. Home/Office matches both", legacy = 0, type = FieldType.WIFI); text("mac", "Router address (BSSID)", legacy = 1, advanced = true); text("ip", "IP address", legacy = 2, advanced = true, hint = "192.168.1.*"); choice("active", "Used for internet", "any" to "Either", "no" to "No", "yes" to "Yes", legacy = 3, advanced = true); out("ssid", "Network name"); out("bssid", "Router address"); out("ip", "IP address") }) {
            if (str("ssid").isNotBlank() && !Places.allowed(ctx)) fail("Android needs location permission to tell apps the Wi-Fi name", Need.LOCATION)
            ctx.network(NetworkCapabilities.TRANSPORT_WIFI).map { l -> val i = ctx.wifiInfo(l); val ip = l?.props?.linkAddresses?.firstOrNull { it.address is java.net.Inet4Address }?.address?.hostAddress.orEmpty(); val name = ssid(i); if (l != null && name.isNotEmpty()) hub.builtins.last["SSID"] = name else hub.builtins.last.remove("SSID")
                on(l != null && accepts("ssid", name) && accepts("mac", i?.bssid) && accepts("ip", ip) && when (str("active")) { "yes" -> l.caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true; "no" -> l.caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) != true; else -> true }, mapOf("ssid" to name, "bssid" to i?.bssid.orEmpty(), "ip" to ip)) }.distinctUntilChanged()
        }
        event("net.wifi_changed", "Wi-Fi changed", "Switched on or off, connected or disconnected", 2105, form = { text("ssid", "Network name", legacy = 2, type = FieldType.WIFI); text("mac", "Router address", legacy = 3, advanced = true); text("state", "What changed", legacy = 4, hint = "connected/disconnected, or enabled/disabled"); out("ssid", "Network name"); out("bssid", "Router address"); out("connected", "true when connected"); out("wifi_state", "enabled, disabled, connected or disconnected") }) {
            var name = ""; var mac = ""
            val net = ctx.network(NetworkCapabilities.TRANSPORT_WIFI).map { l -> if (l == null) "disconnected" to "" else { val i = ctx.wifiInfo(l); name = ssid(i); mac = i?.bssid.orEmpty(); "connected" to name } }.distinctUntilChanged().drop(1).map { it.first }
            val radio = ctx.broadcasts(WifiManager.WIFI_STATE_CHANGED_ACTION).mapNotNull { when (it.getIntExtra(WifiManager.EXTRA_WIFI_STATE, -1)) { WifiManager.WIFI_STATE_ENABLED -> "enabled"; WifiManager.WIFI_STATE_DISABLED -> "disabled"; else -> null } }.distinctUntilChanged().drop(1)
            merge(net, radio).filter { accepts("state", it) && accepts("ssid", name) && accepts("mac", mac) }.map { hit("wifi_state" to it, "connected" to (it == "connected"), "ssid" to name, "bssid" to mac) }
        }
        state("net.wifi_near", "Wi-Fi in range", "A network is nearby, connected or not", 170, needs = setOf(Need.LOCATION), keywords = "scan", note = "Android limits background scans, so this can lag by several minutes", form = { text("ssid", "Network name", legacy = 0, type = FieldType.WIFI); text("mac", "Router address", legacy = 1, advanced = true); text("caps", "Security includes", legacy = 2, advanced = true, hint = "*WPA3*"); slider("level", "Signal at least", 0, 0, 9, legacy = 3); number("channel", "Channel", null, legacy = 4, advanced = true) }) {
            Places.need(ctx); val wm = ctx.getSystemService(WifiManager::class.java)
            @Suppress("DEPRECATION", "MissingPermission")
            merge(flow { while (true) { wm.startScan(); emit(Unit); rest("wifi", hub.prefs.wifiScanSec.coerceAtLeast(30)) } }, ctx.broadcasts(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION).map { }).map {
                val m = wm.scanResults.filter { r -> accepts("ssid", r.SSID) && accepts("mac", r.BSSID) && accepts("caps", r.capabilities) && WifiManager.calculateSignalLevel(r.level, 10) >= (int("level") ?: 0) && (int("channel")?.let { c -> wifiChannel(r.frequency) == c } ?: true) }
                on(m.isNotEmpty(), mapOf("ssid" to m.firstOrNull()?.SSID.orEmpty()))
            }.distinctUntilChanged()
        }
        state("net.mobile", "Mobile data connected", "Online through your mobile network", 110, keywords = "cellular 4g 5g lte", form = { listOf("2G", "3G", "HSPA", "4G", "5G").forEachIndexed { i, g -> switch("g$i", g, true, legacy = i, advanced = true) }; choice("active", "Used for internet", "any" to "Either", "no" to "No", "yes" to "Yes", legacy = 5, advanced = true) }) {
            val tm = ctx.getSystemService(android.telephony.TelephonyManager::class.java)
            ctx.network(NetworkCapabilities.TRANSPORT_CELLULAR).map { l -> val t = if (ctx.has(Manifest.permission.READ_PHONE_STATE) || Build.VERSION.SDK_INT >= 33) runCatching { @Suppress("MissingPermission") tm.dataNetworkType }.getOrDefault(0) else 0
                val g = when (t) { 1, 2, 4, 7, 11, 16 -> 0; 3, 5, 6, 12, 14, 17 -> 1; 8, 9, 10, 15 -> 2; 13, 19 -> 3; 20 -> 4; else -> -1 }
                on(l != null && (g < 0 || bool("g$g")) && when (str("active")) { "yes" -> ctx.cm().let { it.getNetworkCapabilities(it.activeNetwork) }?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) == true; "no" -> ctx.cm().let { it.getNetworkCapabilities(it.activeNetwork) }?.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) != true; else -> true }) }.distinctUntilChanged()
        }
        state("net.online", "Internet works", "The connection really reaches the internet", keywords = "offline online connected") { callbackFlow { val cb = object : ConnectivityManager.NetworkCallback() { override fun onCapabilitiesChanged(n: Network, c: NetworkCapabilities) { trySend(c.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)) } override fun onLost(n: Network) { trySend(false) } }; trySend(ctx.cm().let { it.getNetworkCapabilities(it.activeNetwork) }?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED) == true); ctx.cm().registerDefaultNetworkCallback(cb); awaitClose { ctx.cm().unregisterNetworkCallback(cb) } }.debounce(500).states() }
        fun TriggerScope.inUse(transport: Int, l: Link?): Boolean = l != null && when (str("active")) { "yes" -> ctx.cm().let { it.getNetworkCapabilities(it.activeNetwork) }?.hasTransport(transport) == true; "no" -> ctx.cm().let { it.getNetworkCapabilities(it.activeNetwork) }?.hasTransport(transport) != true; else -> true }
        state("net.vpn", "VPN connected", "A VPN is active", 136, form = { choice("active", "Used for internet", "any" to "Either", "no" to "No", "yes" to "Yes", legacy = 0, advanced = true) }) { ctx.network(NetworkCapabilities.TRANSPORT_VPN).map { inUse(NetworkCapabilities.TRANSPORT_VPN, it) }.states() }
        state("net.ethernet", "Ethernet connected", "A cable network is in use", 161, form = { choice("active", "Used for internet", "any" to "Either", "no" to "No", "yes" to "Yes", legacy = 0, advanced = true) }) { ctx.network(NetworkCapabilities.TRANSPORT_ETHERNET).map { inUse(NetworkCapabilities.TRANSPORT_ETHERNET, it) }.states() }
        state("net.airplane", "Airplane mode", "Airplane mode is on", 100, keywords = "flight") { merge(flowOf(Unit), ctx.broadcasts(Intent.ACTION_AIRPLANE_MODE_CHANGED).map { }).map { android.provider.Settings.Global.getInt(ctx.contentResolver, "airplane_mode_on", 0) == 1 }.states() }
        state("net.autosync", "Auto-sync", "Account sync is on", 135) { callbackFlow { val h = ContentResolver.addStatusChangeListener(ContentResolver.SYNC_OBSERVER_TYPE_SETTINGS) { trySend(Unit) }; trySend(Unit); awaitClose { ContentResolver.removeStatusChangeListener(h) } }.map { ContentResolver.getMasterSyncAutomatically() }.states() }
        state("net.data_usage", "Data used", "You've used more than a set amount", needs = setOf(Need.USAGE_ACCESS), keywords = "mobile limit megabytes", form = { choice("network", "On", "mobile" to "Mobile data", "wifi" to "Wi-Fi"); choice("since", "Since", "day" to "Midnight", "month" to "Start of the month"); number("mb", "More than", 500, 1, unit = "MB", required = true); out("used_mb", "Used, MB") }) {
            if (!FrontApps.canUsage(ctx)) fail("Flowrivo needs usage access to read data use", Need.USAGE_ACCESS)
            poll(300_000) { val n = ZonedDateTime.now(); val d = if (str("since") == "month") n.toLocalDate().withDayOfMonth(1) else n.toLocalDate(); @Suppress("DEPRECATION") val b = ctx.getSystemService(android.app.usage.NetworkStatsManager::class.java).querySummaryForDevice(if (str("network") == "wifi") ConnectivityManager.TYPE_WIFI else ConnectivityManager.TYPE_MOBILE, null, d.atStartOfDay(n.zone).ms(), n.ms()); val mb = (b.rxBytes + b.txBytes) / 1_000_000; on(mb >= (int("mb") ?: 500), mapOf("used_mb" to "$mb")) }.distinctUntilChangedBy { (it as Signal.State).on }
        }
        state("net.bluetooth", "Bluetooth", "Bluetooth is on", 2, form = { choice("status", "Is", "off" to "Off", "on" to "On", default = "on", legacy = 0) }) { merge(flowOf(Unit), ctx.broadcasts(BluetoothAdapter.ACTION_STATE_CHANGED).map { }).map { (ctx.bt()?.isEnabled == true) == (str("status") == "on") }.states() }
        state("net.bt_connected", "Bluetooth device connected", "Headphones, car, watch or anything else", 3, needs = setOf(Need.BLUETOOTH), keywords = "car headphones earbuds", form = { text("name", "Device", hint = "Any if empty", legacy = 0, type = FieldType.BLUETOOTH); text("address", "Address", legacy = 1, advanced = true); out("bt_name", "Device name"); out("bt_address", "Device address") }) {
            needBt(); ctx.connected().map { m -> val d = m.entries.firstOrNull { (a, n) -> accepts("name", n) && accepts("address", a) }; on(d != null, mapOf("bt_name" to d?.value.orEmpty(), "bt_address" to d?.key.orEmpty())) }.distinctUntilChanged()
        }
        event("net.bt_event", "Bluetooth device comes or goes", "Each time a device connects or disconnects", 2080, needs = setOf(Need.BLUETOOTH), form = { text("name", "Device", legacy = 1, type = FieldType.BLUETOOTH); text("address", "Address", legacy = 2, advanced = true); choice("what", "When it", "any" to "Connects or disconnects", "on" to "Connects", "off" to "Disconnects"); out("bt_name", "Device name"); out("bt_address", "Device address"); out("bt_connected", "true when connected") }) {
            needBt(); ctx.broadcasts(BluetoothDevice.ACTION_ACL_CONNECTED, BluetoothDevice.ACTION_ACL_DISCONNECTED).mapNotNull { i -> val d = i.device() ?: return@mapNotNull null; val up = i.action == BluetoothDevice.ACTION_ACL_CONNECTED; if ((accepts("name", d.label()) || accepts("name", d.address)) && accepts("address", d.address) && (str("what") == "any" || (str("what") == "on") == up)) hit("bt_name" to d.label(), "bt_address" to d.address, "bt_connected" to up) else null }
        }
        state("net.bt_near", "Bluetooth device nearby", "Spots tags, beacons and devices without connecting", 4, needs = setOf(Need.BLUETOOTH, Need.LOCATION), keywords = "ble beacon ibeacon tag scan", form = { text("name", "Name", legacy = 0); text("address", "Address", legacy = 1); switch("classic", "Look for classic Bluetooth too", legacy = 3, advanced = true); switch("le", "Look for low-energy devices", true, legacy = 4, advanced = true); switch("unpaired", "Include devices you haven't paired", true, legacy = 5, advanced = true); text("uuid", "Service or iBeacon UUID", advanced = true); number("rssi", "Signal stronger than", -90, -120, 0, unit = "dBm", advanced = true); number("lost", "Gone after", 60, 10, unit = "s", advanced = true); out("bt_name", "Name"); out("bt_address", "Address"); out("bt_rssi", "Signal") }) {
            if (Build.VERSION.SDK_INT >= 31 && !ctx.has(Manifest.permission.BLUETOOTH_SCAN)) fail("Flowrivo can't scan for devices yet", Need.BLUETOOTH)
            if (!bool("le") && !bool("classic")) fail("Choose what to look for")
            merge(flowOf(Unit), ctx.broadcasts(BluetoothAdapter.ACTION_STATE_CHANGED).filter { it.getIntExtra(BluetoothAdapter.EXTRA_STATE, 0) in setOf(BluetoothAdapter.STATE_ON, BluetoothAdapter.STATE_OFF) }.map { }).flatMapLatest { if (ctx.bt()?.isEnabled == true) nearby() else if (ctx.bt() == null) fail("This phone has no Bluetooth") else flowOf(on(false)) }.distinctUntilChangedBy { (it as Signal.State).on }
        }
        state("net.nfc", "NFC", "NFC is on", 195, form = { choice("status", "Is", "off" to "Off", "on" to "On", default = "on", legacy = 0) }) { merge(flowOf(Unit), ctx.broadcasts(NfcAdapter.ACTION_ADAPTER_STATE_CHANGED).map { }).map { (NfcAdapter.getDefaultAdapter(ctx)?.isEnabled == true) == (str("status") == "on") }.states() }
        event("net.nfc_tag", "NFC tag", "You tap a tag with the phone", 2076, keywords = "tap sticker", form = { text("id", "Tag id", legacy = 0, type = FieldType.NFC); text("content", "Content", legacy = 1); out("nfc_id", "Tag id"); out("nfc_payload", "Tag content") }) { if (NfcAdapter.getDefaultAdapter(ctx) == null) fail("This phone has no NFC"); hub.signals.nfc.filter { accepts("id", it["nfc_id"]) && accepts("content", it["nfc_payload"]) }.map { Signal.Event(it) } }
        event("net.http", "HTTP request", "Another device calls a web address on this phone", 2089, keywords = "webhook server api", form = { number("port", "Port", 1821, 1025, 65535, required = true); choice("method", "Method", "any" to "Any", "GET" to "GET", "POST" to "POST", "HEAD" to "HEAD", "PUT" to "PUT", "PATCH" to "PATCH", "DELETE" to "DELETE"); text("path", "Path", hint = "/lights/*"); text("quick", "Answer with this text", hint = "Empty waits for HTTP response", advanced = true); text("token", "Require token", hint = "Sent as ?token= or a Bearer header"); switch("wifi", "Only from my local network", true, advanced = true); number("timeout", "Wait for reply", 10, 1, unit = "s", advanced = true)
            out("http_id", "Request id, for HTTP response"); out("http_method", "Method"); out("http_path", "Path"); out("http_query", "Query"); out("http_body", "Body"); out("http_file", "Uploaded file"); out("http_headers", "Headers") }) {
            val p = int("port") ?: 1821
            fun same(a: String?) = java.security.MessageDigest.isEqual(a.orEmpty().toByteArray(), str("token").toByteArray())
            HttpHub.listen(hub, p, bool("wifi"), (int("timeout") ?: 10) * 1000L) { h -> if (str("method") != "any" && h.method != str("method") || !accepts("path", h.path)) HttpHub.Verdict.NOT_MINE else if (str("token").isBlank() || same(h.query["token"]) || same(h.headers["authorization"]?.removePrefix("Bearer "))) HttpHub.Verdict.YES else HttpHub.Verdict.WRONG_TOKEN }.onEach { h -> if (str("quick").isNotEmpty()) h.reply.complete(HttpReply(200, body = str("quick"))) }.map { h -> Signal.Event(mapOf("http_id" to h.id, "http_method" to h.method, "http_path" to h.path, "http_query" to h.query.entries.joinToString("&") { "${it.key}=${it.value}" }, "http_body" to h.body, "http_file" to h.file, "http_headers" to h.headers.entries.joinToString("\n") { "${it.key}: ${it.value}" }) + h.query.filterKeys { VAR_NAME.matches(it) }.mapKeys { it.key.lowercase() }) }
        }
        event("net.mqtt", "MQTT message", "A message arrives from your broker", keywords = "home assistant iot smart", form = { text("topic", "Topic", required = true, hint = "home/+/state"); text("payload", "Message"); out("mqtt_topic", "Topic"); out("mqtt_payload", "Message") }) { Mqtt.subscribe(hub, str("topic")).filter { accepts("payload", it.second) }.map { hit("mqtt_topic" to it.first, "mqtt_payload" to it.second) } }
    }
}

private fun wifiChannel(mhz: Int) = when { mhz == 2484 -> 14; mhz < 3000 -> (mhz - 2407) / 5; mhz >= 5955 -> (mhz - 5950) / 5; else -> (mhz - 5000) / 5 }

/** NOAA sunrise equation; good to about a minute away from the poles. */
object Sun {
    fun at(lat: Double, lon: Double, day: LocalDate, event: String, zone: ZoneId): ZonedDateTime? = at(lat, lon, day, if (event == "dawn" || event == "dusk") -6.0 else -0.833, event == "sunrise" || event == "dawn", zone)
    fun at(lat: Double, lon: Double, day: LocalDate, elevation: Double, rising: Boolean, zone: ZoneId): ZonedDateTime? {
        fun rad(d: Double) = Math.toRadians(d)
        val n = day.toEpochDay() + 2440587.5 - 2451545.0 + 0.0008 + 0.5
        val j = n - lon / 360; val m = (357.5291 + 0.98560028 * j).mod(360.0)
        val c = 1.9148 * Math.sin(rad(m)) + 0.02 * Math.sin(rad(2 * m)) + 0.0003 * Math.sin(rad(3 * m)); val l = (m + c + 180 + 102.9372).mod(360.0)
        val transit = 2451545.0 + j + 0.0053 * Math.sin(rad(m)) - 0.0069 * Math.sin(rad(2 * l)); val sd = Math.sin(rad(l)) * Math.sin(rad(23.44)); val cd = Math.cos(Math.asin(sd))
        val h = (Math.sin(rad(elevation)) - Math.sin(rad(lat)) * sd) / (Math.cos(rad(lat)) * cd); if (h < -1 || h > 1) return null
        val w = Math.toDegrees(Math.acos(h)) / 360; val jd = if (rising) transit - w else transit + w
        return Instant.ofEpochMilli(((jd - 2440587.5) * 86400000).toLong()).atZone(zone)
    }
}
