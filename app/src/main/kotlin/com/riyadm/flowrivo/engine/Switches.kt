package com.riyadm.flowrivo.engine

import android.app.UiModeManager
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothManager
import android.content.Context
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.nfc.NfcAdapter
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.telephony.TelephonyManager
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.shell.Shell
import com.riyadm.flowrivo.system.has
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull

/**
 * The switches Android keeps for itself, which a flow can put back when it ends: Wi-Fi, Bluetooth, mobile data, airplane mode,
 * dark theme, car mode, Battery Saver, location, NFC and the screen saver. Any app may read them. Changing one takes a shell, or for some
 * the secure settings permission. One that can't be read is never touched, and without a way to change them they stay as they are.
 */
object Switches {
    private const val P = "sw."
    /** [direct] changes it without a shell and says whether Android agreed. [shell] is the command that does the same. [holds] tells whether the phone really followed. */
    private class Switch(val key: String, val label: String, val read: Context.() -> Int?, val shell: (Int) -> String, val same: (Int, Int) -> Boolean = { a, b -> a == b }, val holds: Context.(Int) -> Boolean = { true }, val direct: Context.(Int) -> Boolean = { false })

    private fun word(v: Int) = if (v == 1) "enable" else "disable"
    private fun Context.secret() = has("android.permission.WRITE_SECURE_SETTINGS")
    private fun Context.bt() = getSystemService(BluetoothManager::class.java)?.adapter
    private fun Context.night() = getSystemService(UiModeManager::class.java)
    private fun Context.wifi() = getSystemService(WifiManager::class.java)

    private val WIFI = Switch("wifi", "Wi-Fi", { @Suppress("DEPRECATION") when (wifi().wifiState) { WifiManager.WIFI_STATE_ENABLED, WifiManager.WIFI_STATE_ENABLING -> 1; WifiManager.WIFI_STATE_DISABLED, WifiManager.WIFI_STATE_DISABLING -> 0; else -> null } }, { "svc wifi ${word(it)}" }) { v -> @Suppress("DEPRECATION") (Build.VERSION.SDK_INT < 29 && wifi().setWifiEnabled(v == 1)) }
    private val BLUETOOTH = Switch("bt", "Bluetooth", { when (bt()?.state) { BluetoothAdapter.STATE_ON, BluetoothAdapter.STATE_TURNING_ON -> 1; BluetoothAdapter.STATE_OFF, BluetoothAdapter.STATE_TURNING_OFF -> 0; else -> null } }, { "svc bluetooth ${word(it)}" }) { v -> @Suppress("DEPRECATION", "MissingPermission") (Build.VERSION.SDK_INT < 33 && bt()?.let { if (v == 1) it.enable() else it.disable() } == true) }
    /** While it's on, this also holds which radios were switched on again by hand, because turning it on cuts them all. */
    private val AIRPLANE = Switch("air", "airplane mode", { if (Settings.Global.getInt(contentResolver, Settings.Global.AIRPLANE_MODE_ON) == 0) 0 else 1 + 2 * (WIFI.read(this) ?: 0) + 4 * (BLUETOOTH.read(this) ?: 0) }, { v ->
        // Android 8 to 10 let only root announce it. Refused, the setting goes back, or it would say one thing and the radios do another.
        if (Build.VERSION.SDK_INT >= 30) "cmd connectivity airplane-mode ${word(v and 1)}" else "settings put global airplane_mode_on ${v and 1}; am broadcast -a android.intent.action.AIRPLANE_MODE --ez state ${v and 1 == 1} || { settings put global airplane_mode_on ${1 - (v and 1)}; false; }"
    }, { a, b -> a and 1 == b and 1 })
    /** Following a schedule comes in two kinds since Android 13. Without knowing which, it's left alone. */
    private val DARK = Switch("dark", "the dark theme", { when (val m = night().nightMode) { 0, 1, 2 -> m; 3 -> if (Build.VERSION.SDK_INT < 33) 3 else 3 + Settings.Secure.getInt(contentResolver, "ui_night_mode_custom_type"); else -> null } }, { v ->
        "cmd uimode night " + when (v) { 0 -> "auto"; 1 -> "no"; 2 -> "yes"; 4 -> "custom_bedtime"; else -> if (Build.VERSION.SDK_INT < 33) "custom" else "custom_schedule" }
        // Android 9 looks at the setting itself again when car mode changes. 8.1 doesn't, and is left to the shell.
    }) { v -> Build.VERSION.SDK_INT < 29 && v < 3 && secret() && Settings.Secure.putInt(contentResolver, "ui_night_mode", v) && night().run { enableCarMode(0); disableCarMode(0); nightMode == v } }
    private val SWITCHES = listOf(
        AIRPLANE, WIFI, BLUETOOTH,
        Switch("data", "mobile data", { @Suppress("MissingPermission") getSystemService(TelephonyManager::class.java).let { if (it.simState == TelephonyManager.SIM_STATE_READY) (if (it.isDataEnabled) 1 else 0) else null } }, { "svc data ${word(it)}" }),
        DARK,
        // Nobody needs a shell for this one.
        Switch("car", "car mode", { if (night().currentModeType == android.content.res.Configuration.UI_MODE_TYPE_CAR) 1 else 0 }, { "cmd uimode car ${if (it == 1) "yes" else "no"}" }) { v -> night().run { if (v == 1) enableCarMode(0) else disableCarMode(0); true } },
        // The setting changes at once, the phone follows a moment later. While it charges, the phone may not follow at all, so that's what counts in the end.
        Switch("saver", "Battery Saver", { Settings.Global.getInt(contentResolver, "low_power", if (getSystemService(PowerManager::class.java).isPowerSaveMode) 1 else 0) }, { "settings put global low_power $it" }, holds = { v -> getSystemService(PowerManager::class.java).isPowerSaveMode == (v == 1) }) { v -> secret() && Settings.Global.putInt(contentResolver, "low_power", v) },
        Switch("loc", "location", { @Suppress("DEPRECATION") if (Build.VERSION.SDK_INT >= 28) (if (getSystemService(LocationManager::class.java).isLocationEnabled) 3 else 0) else Settings.Secure.getInt(contentResolver, Settings.Secure.LOCATION_MODE) }, { v ->
            if (Build.VERSION.SDK_INT >= 28) "settings put secure location_mode $v" else "settings put secure location_providers_allowed ${if (v == 1 || v == 3) "+" else "-"}gps; settings put secure location_providers_allowed ${if (v >= 2) "+" else "-"}network"
        }) { v -> @Suppress("DEPRECATION") (secret() && Settings.Secure.putInt(contentResolver, Settings.Secure.LOCATION_MODE, v)) },
        Switch("nfc", "NFC", { NfcAdapter.getDefaultAdapter(this)?.let { if (it.isEnabled) 1 else 0 } }, { "svc nfc ${word(it)}" }),
        Switch("dream", "the screen saver", { Settings.Secure.getInt(contentResolver, "screensaver_enabled") }, { "settings put secure screensaver_enabled $it" }) { v -> secret() && Settings.Secure.putInt(contentResolver, "screensaver_enabled", v) },
    )
    private fun Switch.now(c: Context): Int? = runCatching { read(c) }.getOrNull()

    /** Everything a flow can put back, as it is now. */
    fun take(hub: Hub): Map<String, Int> = DeviceSnapshot.take(hub.app) + SWITCHES.mapNotNull { s -> s.now(hub.app)?.let { P + s.key to it } }

    /** The same once a task is done. Android takes some switches, such as mobile data, on a detour, so a look right away could still see the old state. */
    suspend fun after(hub: Hub): Map<String, Int> { delay(400); return take(hub) }

    /** Puts [values] back. Returns a line for the flow when Android didn't go along with a switch, or null when all is well. */
    suspend fun restore(hub: Hub, values: Map<String, Int>): String? {
        DeviceSnapshot.restore(hub.app, values.filterKeys { !it.startsWith(P) })
        val want = SWITCHES.mapNotNull { s -> values[P + s.key]?.let { s to it } }.toMap(LinkedHashMap()); if (want.isEmpty()) return null
        val shell = hub.shell.route() != Shell.Route.NONE; val refused = ArrayList<String>()
        suspend fun put(s: Switch, v: Int): Boolean {
            val was = s.now(hub.app) ?: return false; if (s.same(was, v)) return false
            if (!runCatching { s.direct(hub.app, v) }.getOrDefault(false)) { if (!shell) return false; try { hub.shell.run(s.shell(v)) } catch (e: CancellationException) { throw e } catch (e: Exception) { refused += s.label; return false } }
            if (withTimeoutOrNull(6_000) { while (s.now(hub.app)?.let { s.same(it, v) } != true || !runCatching { s.holds(hub.app, v) }.getOrDefault(true)) delay(200) } == null) refused += s.label
            return true
        }
        want.remove(AIRPLANE)?.let { v -> if (put(AIRPLANE, v)) { delay(2_500); if (v and 1 == 1) { want.putIfAbsent(WIFI, v shr 1 and 1); want.putIfAbsent(BLUETOOTH, v shr 2 and 1) } } }
        want.forEach { (s, v) -> put(s, v) }
        return if (refused.isEmpty()) null else "Ended, but Android didn't put ${refused.joinToString(" and ")} back"
    }

    /** Whether this phone lets us put back what the original's action [code] changed. Decides what an import promises. */
    fun covers(hub: Hub, code: Int): Boolean = hub.shell.quickRoute() != Shell.Route.NONE || when (code) {
        425 -> Build.VERSION.SDK_INT < 29; 294 -> Build.VERSION.SDK_INT < 33; 175, 332 -> hub.app.secret(); 989 -> Build.VERSION.SDK_INT < 29 && hub.app.secret(); else -> false
    }
}
