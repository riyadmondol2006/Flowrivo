package com.riyadm.flowrivo.system

import android.app.NotificationManager
import android.app.UiModeManager
import android.app.WallpaperManager
import android.bluetooth.BluetoothManager
import android.content.*
import android.content.res.Configuration
import android.hardware.display.DisplayManager
import android.location.LocationManager
import android.media.AudioManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
import android.os.*
import android.provider.Settings
import android.telephony.TelephonyManager
import android.view.Display
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Explain
import java.time.LocalDateTime
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle
import java.util.Locale

/** Read-only variables such as `%BATT`. Values are worked out when asked for, never cached. */
class BuiltIns(private val ctx: Context, private val hub: Hub) {
    data class Info(val name: String, val label: String, val group: String)

    /** Last known values that only events can tell us, such as the latest caller. */
    val last = java.util.concurrent.ConcurrentHashMap<String, String>()

    private fun <T> sys(c: Class<T>): T = ctx.getSystemService(c)
    private fun fmt(p: String) = LocalDateTime.now().format(DateTimeFormatter.ofPattern(p, Locale.getDefault()))
    private fun battery() = ctx.sticky(Intent.ACTION_BATTERY_CHANGED)
    private fun setting(name: String) = Settings.System.getString(ctx.contentResolver, name).orEmpty()
    private fun global(name: String) = Settings.Global.getString(ctx.contentResolver, name).orEmpty()
    private fun vol(s: Int) = sys(AudioManager::class.java).getStreamVolume(s).toString()
    private fun onOff(b: Boolean) = if (b) "on" else "off"

    private val table: LinkedHashMap<String, Pair<Info, () -> String?>> = LinkedHashMap()
    private fun add(group: String, name: String, label: String, f: () -> String?) { table[name] = Info(name, label, group) to f }

    val all: List<Info> get() = table.values.map { it.first }
    fun get(name: String): String? = last[name]?.takeIf { name !in LIVE } ?: table[name]?.let { runCatching { it.second() }.getOrNull() }

    init {
        "Time".let { g ->
            add(g, "TIME", "Time") { fmt("HH.mm") }; add(g, "TIMES", "Seconds since 1970") { (System.currentTimeMillis() / 1000).toString() }; add(g, "TIMEMS", "Milliseconds since 1970") { System.currentTimeMillis().toString() }
            add(g, "DATE", "Date") { fmt("yyyy-MM-dd") }; add(g, "DAYW", "Day of the week") { LocalDateTime.now().dayOfWeek.getDisplayName(TextStyle.FULL, Locale.getDefault()) }; add(g, "DAYM", "Day of the month") { fmt("d") }
            add(g, "MONTH", "Month") { fmt("MMMM") }; add(g, "YEAR", "Year") { fmt("yyyy") }; add(g, "HOUR", "Hour") { fmt("H") }; add(g, "MINUTE", "Minute") { fmt("m") }; add(g, "TZONE", "Time zone") { ZonedDateTime.now().zone.id }
            add(g, "NEXTALARM", "Next alarm, in seconds since 1970") { sys(android.app.AlarmManager::class.java).nextAlarmClock?.let { (it.triggerTime / 1000).toString() } ?: "" }; add(g, "UPS", "Seconds since the phone started") { (SystemClock.elapsedRealtime() / 1000).toString() }
        }
        "Battery".let { g ->
            add(g, "BATT", "Battery level") { battery()?.let { (it.getIntExtra("level", 0) * 100 / it.getIntExtra("scale", 100).coerceAtLeast(1)).toString() } }
            add(g, "CHARGING", "Charging") { ((battery()?.getIntExtra("plugged", 0) ?: 0) != 0).toString() }; add(g, "PLUGGED", "Power source") { when (battery()?.getIntExtra("plugged", 0)) { 1 -> "ac"; 2 -> "usb"; 4 -> "wireless"; 8 -> "dock"; else -> "none" } }
            add(g, "BATTTEMP", "Battery temperature °C") { battery()?.let { (it.getIntExtra("temperature", 0) / 10.0).toString() } }; add(g, "SAVER", "Battery Saver") { onOff(sys(PowerManager::class.java).isPowerSaveMode) }
        }
        "Network".let { g ->
            add(g, "WIFI", "Wi-Fi on") { onOff(sys(WifiManager::class.java).isWifiEnabled) }; add(g, "WIFII", "Wi-Fi details") { wifi()?.let { "${it.ssid} ${it.rssi} dBm ${it.linkSpeed} Mbps" } ?: "" }
            add(g, "SSID", "Wi-Fi name") { wifi()?.let { w -> w.ssid?.trim('"')?.takeIf { it != "<unknown ssid>" } ?: last["SSID"] } ?: "" }; add(g, "NETWORK", "Connection type") { net() }; add(g, "ONLINE", "Internet works") { caps()?.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED).let { it == true }.toString() }
            add(g, "BLUE", "Bluetooth on") { onOff(sys(BluetoothManager::class.java).adapter?.isEnabled == true) }; add(g, "AIR", "Airplane mode") { onOff(global("airplane_mode_on") == "1") }; add(g, "AIRR", "Radios off in airplane mode") { global("airplane_mode_radios") }; add(g, "VPN", "VPN connected") { onOff(caps()?.hasTransport(NetworkCapabilities.TRANSPORT_VPN) == true) }
            add(g, "ROAM", "Roaming") { onOff(sys(TelephonyManager::class.java).isNetworkRoaming) }; add(g, "SIMSTATE", "SIM card") { when (sys(TelephonyManager::class.java).simState) { TelephonyManager.SIM_STATE_ABSENT -> "absent"; TelephonyManager.SIM_STATE_PIN_REQUIRED -> "pin"; TelephonyManager.SIM_STATE_PUK_REQUIRED -> "puk"; TelephonyManager.SIM_STATE_NETWORK_LOCKED -> "netlocked"; TelephonyManager.SIM_STATE_READY -> "ready"; else -> "unknown" } }; add(g, "TNET", "Mobile operator") { sys(TelephonyManager::class.java).networkOperatorName }; add(g, "IPADDR", "Local IP address") { Net.localIp(ctx) }
        }
        "Sound".let { g ->
            add(g, "VOLM", "Media volume") { vol(AudioManager.STREAM_MUSIC) }; add(g, "VOLR", "Ring volume") { vol(AudioManager.STREAM_RING) }; add(g, "VOLN", "Notification volume") { vol(AudioManager.STREAM_NOTIFICATION) }; add(g, "VOLA", "Alarm volume") { vol(AudioManager.STREAM_ALARM) }; add(g, "VOLC", "Call volume") { vol(AudioManager.STREAM_VOICE_CALL) }; add(g, "VOLS", "System volume") { vol(AudioManager.STREAM_SYSTEM) }; add(g, "VOLD", "Dial tone volume") { vol(AudioManager.STREAM_DTMF) }
            add(g, "RINGER", "Sound mode") { when (sys(AudioManager::class.java).ringerMode) { 0 -> "silent"; 1 -> "vibrate"; else -> "sound" } }; add(g, "SPHONE", "Speakerphone") { onOff(@Suppress("DEPRECATION") sys(AudioManager::class.java).isSpeakerphoneOn) }; add(g, "MIC", "Microphone muted") { sys(AudioManager::class.java).isMicrophoneMute.toString() }
            add(g, "MUSIC", "Something is playing") { sys(AudioManager::class.java).isMusicActive.toString() }; add(g, "MTRACK", "Song title") { Media.now(ctx)?.title ?: "" }; add(g, "MARTIST", "Artist") { Media.now(ctx)?.artist ?: "" }; add(g, "MALBUM", "Album") { Media.now(ctx)?.album ?: "" }; add(g, "MAPP", "Player app") { Media.now(ctx)?.pkg ?: "" }
            add(g, "INTERRUPT", "Do Not Disturb") { when (sys(NotificationManager::class.java).currentInterruptionFilter) { 1 -> "off"; 2 -> "priority"; 3 -> "none"; 4 -> "alarms"; else -> "" } }
        }
        "Display".let { g ->
            add(g, "SCREEN", "Screen on") { onOff(sys(PowerManager::class.java).isInteractive) }; add(g, "LOCKED", "Phone locked") { sys(android.app.KeyguardManager::class.java).isKeyguardLocked.toString() }; add(g, "BRIGHT", "Brightness") { setting("screen_brightness") }; add(g, "BRIGHTAUTO", "Adaptive brightness") { onOff(setting("screen_brightness_mode") == "1") }
            add(g, "DTOUT", "Screen timeout, seconds") { (setting("screen_off_timeout").toLongOrNull()?.div(1000))?.toString() }; add(g, "DARK", "Dark theme") { onOff(ctx.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK == Configuration.UI_MODE_NIGHT_YES) }; add(g, "ROTATION", "Rotation") { (sys(DisplayManager::class.java).getDisplay(Display.DEFAULT_DISPLAY).rotation * 90).toString() }
            add(g, "SCREENW", "Screen width, pixels") { ctx.resources.displayMetrics.widthPixels.toString() }; add(g, "SCREENH", "Screen height, pixels") { ctx.resources.displayMetrics.heightPixels.toString() }; add(g, "KEYG", "Keyguard shown") { sys(android.app.KeyguardManager::class.java).isKeyguardLocked.toString() }
        }
        "App".let { g -> add(g, "APP", "App in front") { FrontApps.current(ctx, hub)?.pkg }; add(g, "APPNAME", "App in front, by name") { FrontApps.current(ctx, hub)?.pkg?.let { Apps.label(ctx, it) } }; add(g, "WIN", "Window title") { Access.service?.let { s -> s.windows.firstOrNull { it.isActive }?.title?.toString() } ?: last["WIN"].orEmpty() }; add(g, "LAPP", "App used before this one") { FrontApps.current(ctx, hub); FrontApps.before }; add(g, "NTITLE", "Latest notification's title") { NoteListener.lastTitle }; add(g, "LAUNCHER", "Home app") { Apps.launcher(ctx) } }
        "Place".let { g ->
            add(g, "LOC", "Last location") { Places.last(ctx)?.let { "${it.latitude},${it.longitude}" } }; add(g, "LOCACC", "Location accuracy, metres") { Places.last(ctx)?.accuracy?.toInt()?.toString() }; add(g, "LOCALT", "Altitude, metres") { Places.last(ctx)?.altitude?.toInt()?.toString() }; add(g, "LOCSPD", "Speed, metres per second") { Places.last(ctx)?.speed?.toString() }
            add(g, "LOCTMS", "Location time, seconds since 1970") { Places.last(ctx)?.time?.div(1000)?.toString() }; add(g, "GPS", "Location switched on") { onOff(sys(LocationManager::class.java).let { if (Build.VERSION.SDK_INT >= 28) it.isLocationEnabled else Settings.Secure.getInt(ctx.contentResolver, "location_mode", 0) != 0 }) }; add(g, "CELLSRV", "Mobile service") { @Suppress("MissingPermission") when (sys(TelephonyManager::class.java).serviceState?.state) { android.telephony.ServiceState.STATE_IN_SERVICE -> "service"; android.telephony.ServiceState.STATE_OUT_OF_SERVICE -> "noservice"; android.telephony.ServiceState.STATE_EMERGENCY_ONLY -> "emergency"; android.telephony.ServiceState.STATE_POWER_OFF -> "off"; else -> "" } }; add(g, "CELLID", "Mobile tower") { Cells.current(ctx).firstOrNull() ?: "" }; add(g, "CELLSIG", "Mobile signal, 0 to 4") { Cells.level(ctx)?.toString() ?: "" }
        }
        "Calls and texts".let { g ->
            add(g, "CNUM", "Last caller's number") { ringing("CNUM") ?: call(false)?.number.orEmpty() }; add(g, "CNAME", "Last caller's name") { ringing("CNAME") ?: call(false)?.name.orEmpty() }; add(g, "CDATE", "Date of the last call you got") { call(false)?.at?.day() ?: "" }; add(g, "CTIME", "Time of the last call you got") { call(false)?.at?.clock() ?: "" }; add(g, "CDUR", "Length of the last call you got, seconds") { call(false)?.seconds?.toString() ?: "" }
            add(g, "CONUM", "Last number you called") { call(true)?.number.orEmpty() }; add(g, "CONAME", "Last person you called") { call(true)?.name.orEmpty() }; add(g, "CODATE", "Date of the last call you made") { call(true)?.at?.day() ?: "" }; add(g, "COTIME", "Time of the last call you made") { call(true)?.at?.clock() ?: "" }; add(g, "CODUR", "Length of the last call you made, seconds") { call(true)?.seconds?.toString() ?: "" }
            add(g, "SMSRF", "Last text from") { text()?.number ?: last["SMSRF"].orEmpty() }; add(g, "SMSRN", "Last text sender's name") { text()?.let { it.name ?: "" } ?: last["SMSRN"].orEmpty() }; add(g, "SMSRB", "Last text") { text()?.body ?: last["SMSRB"].orEmpty() }; add(g, "SMSRD", "Last text date") { text()?.at?.day() ?: "" }; add(g, "SMSRT", "Last text time") { text()?.at?.clock() ?: "" }
        }
        "Mail".let { g -> listOf("EFROM" to "Last K-9 or Thunderbird email from", "ESUBJ" to "Its subject", "EDATE" to "Its date", "ETIME" to "Its time").forEach { (n, l) -> add(g, n, l) { "" } } }
        "Calendar".let { g -> add(g, "CALTITLE", "Current event") { now()?.title ?: "" }; add(g, "CALDESCR", "Current event's description") { now()?.text ?: "" }; add(g, "CALLOC", "Current event's place") { now()?.place ?: "" }; add(g, "CALS", "Your calendars") { Calendars.list(ctx).joinToString(",") { it.second } } }
        "Sensors".let { g ->
            add(g, "LIGHT", "Light, lux") { reading("LIGHT", android.hardware.Sensor.TYPE_LIGHT) }; add(g, "TEMP", "Air temperature °C") { reading("TEMP", android.hardware.Sensor.TYPE_AMBIENT_TEMPERATURE) }; add(g, "PRESSURE", "Air pressure, hPa") { reading("PRESSURE", android.hardware.Sensor.TYPE_PRESSURE) }
            add(g, "HUMIDITY", "Humidity, percent") { reading("HUMIDITY", android.hardware.Sensor.TYPE_RELATIVE_HUMIDITY) }; add(g, "MFIELD", "Magnetic field, µT") { reading("MFIELD", android.hardware.Sensor.TYPE_MAGNETIC_FIELD) }; add(g, "HEART", "Last heart rate a trigger saw") { "" }
        }
        "Phone".let { g ->
            add(g, "DEVID", "Device") { Build.DEVICE }; add(g, "DEVMOD", "Model") { Build.MODEL }; add(g, "DEVMAN", "Maker") { Build.MANUFACTURER }; add(g, "DEVPROD", "Product") { Build.PRODUCT }; add(g, "SDK", "Android API level") { Build.VERSION.SDK_INT.toString() }; add(g, "ANDROID", "Android version") { Build.VERSION.RELEASE }
            add(g, "MEMF", "Free memory, MB") { ActivityMem.freeMb(ctx).toString() }; add(g, "STORF", "Free storage, MB") { (StatFs(Environment.getDataDirectory().path).availableBytes / 1048576).toString() }; add(g, "SDCARD", "Shared storage folder") { Environment.getExternalStorageDirectory().path }; add(g, "LANG", "Language") { Locale.getDefault().toLanguageTag() }
            add(g, "WALLID", "Wallpaper id") { WallpaperManager.getInstance(ctx).getWallpaperId(WallpaperManager.FLAG_SYSTEM).toString() }; add(g, "UIMODE", "Mode") { when (sys(UiModeManager::class.java).currentModeType) { Configuration.UI_MODE_TYPE_CAR -> "car"; Configuration.UI_MODE_TYPE_DESK -> "desk"; Configuration.UI_MODE_TYPE_TELEVISION -> "tv"; else -> "normal" } }; add(g, "STEPS", "Steps since start-up") { last["STEPS"] ?: "" }; add(g, "IMETHOD", "Keyboard in use") { Settings.Secure.getString(ctx.contentResolver, "default_input_method").orEmpty() }; add(g, "SPEECH", "Last text said out loud") { "" }; add(g, "ROOT", "This phone is rooted") { hub.shell.hasSu().toString() }
        }
        "Flowrivo".let { g ->
            add(g, "PACTIVE", "Active flows") { hub.engine.status.value.filterValues { it.active }.keys.mapNotNull { hub.store.now.flow(it)?.name }.joinToString(",") }; add(g, "PENABLED", "Flows switched on") { hub.store.now.flows.filter { it.enabled }.joinToString(",") { it.name } }; add(g, "TRUN", "Tasks running") { hub.runner.running().joinToString(",") { it.task.name } }
            add(g, "CLIP", "Clipboard, when Android lets us read it") { Clip.read(ctx) }; add(g, "PRIV", "Shell access") { hub.shell.quickRoute().label }; add(g, "LASTERR", "Last error") { "" }; add(g, "APPVER", "Flowrivo version") { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }
        }
    }

    /** Names a trigger also remembers, for when Android won't tell us. The remembered one goes stale once that trigger is off. */
    private val LIVE = setOf("SSID", "CNUM", "CNAME", "SMSRF", "SMSRN", "SMSRB", "LIGHT", "TEMP", "PRESSURE", "HUMIDITY", "MFIELD")
    @Suppress("DEPRECATION") private fun wifi() = sys(WifiManager::class.java).connectionInfo?.takeIf { it.networkId != -1 || it.linkSpeed > 0 }
    private fun now() = System.currentTimeMillis().let { t -> Calendars.instances(ctx, t, t).filter { t >= it.start && t < it.end }.minByOrNull { it.allDay } }
    private class Entry(val number: String, val name: String?, val at: Long, val seconds: Long, val body: String)
    private fun Long.day() = at("yyyy-MM-dd"); private fun Long.clock() = at("HH.mm")
    private fun Long.at(p: String) = java.time.Instant.ofEpochMilli(this).atZone(java.time.ZoneId.systemDefault()).format(DateTimeFormatter.ofPattern(p, Locale.getDefault()))
    /** A call that's still going on isn't in the history yet, but a trigger may have seen it. */
    @Suppress("DEPRECATION") private fun ringing(n: String) = last[n]?.takeIf { it.isNotEmpty() && (!ctx.has(android.Manifest.permission.READ_CALL_LOG) || sys(TelephonyManager::class.java).callState != TelephonyManager.CALL_STATE_IDLE) }
    private fun call(out: Boolean): Entry? = newest(android.provider.CallLog.Calls.CONTENT_URI, arrayOf("number", "date", "duration"), if (out) "type=2" else "type<>2")
    private fun text(): Entry? = newest(android.provider.Telephony.Sms.Inbox.CONTENT_URI, arrayOf("address", "date", "body"), null)
    private fun newest(u: android.net.Uri, cols: Array<String>, where: String?): Entry? = runCatching { ctx.contentResolver.query(u, cols, where, null, "date DESC")?.use { q -> if (!q.moveToFirst()) null else Entry(q.getString(0).orEmpty(), People.name(ctx, q.getString(0).orEmpty()), q.getLong(1), if (cols[2] == "duration") q.getLong(2) else 0, if (cols[2] == "body") q.getString(2).orEmpty() else "") } }.getOrNull()
    /** A fresh reading when there's time to wait for one. The screen must never wait, so there it's the last one. */
    private fun reading(name: String, type: Int): String {
        val old = last[name].orEmpty(); if (Looper.myLooper() == Looper.getMainLooper()) return old
        val sm = sys(android.hardware.SensorManager::class.java); val s = sm.getDefaultSensor(type) ?: return ""
        val got = java.util.concurrent.CompletableFuture<FloatArray>(); val l = object : android.hardware.SensorEventListener { override fun onSensorChanged(e: android.hardware.SensorEvent) { if (e.values[0].isFinite() && kotlin.math.abs(e.values[0]) < 1e8f) got.complete(e.values.clone()) } override fun onAccuracyChanged(s: android.hardware.Sensor?, a: Int) {} }
        sm.registerListener(l, s, android.hardware.SensorManager.SENSOR_DELAY_FASTEST, Handler(Looper.getMainLooper()))
        val v = try { got.get(800, java.util.concurrent.TimeUnit.MILLISECONDS) } catch (e: java.util.concurrent.TimeoutException) { return old } finally { sm.unregisterListener(l) }
        val x = if (type == android.hardware.Sensor.TYPE_MAGNETIC_FIELD) kotlin.math.sqrt(v[0] * v[0] + v[1] * v[1] + v[2] * v[2]) else v[0]
        return (Math.round(x * 10) / 10.0).toBigDecimal().stripTrailingZeros().toPlainString().also { last[name] = it }
    }
    private fun caps() = sys(ConnectivityManager::class.java).let { it.getNetworkCapabilities(it.activeNetwork) }
    private fun net() = caps().let { c -> when { c == null -> "none"; c.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"; c.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"; c.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> "ethernet"; c.hasTransport(NetworkCapabilities.TRANSPORT_BLUETOOTH) -> "bluetooth"; c.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> "vpn"; else -> "other" } }
}
