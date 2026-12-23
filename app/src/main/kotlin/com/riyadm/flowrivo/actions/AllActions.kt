package com.riyadm.flowrivo.actions

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.os.Build
import android.provider.Settings
import com.riyadm.flowrivo.*
import com.riyadm.flowrivo.core.*
import com.riyadm.flowrivo.system.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

object AllActions {
    val registry: ActionRegistry by lazy {
        MapRegistry((CoreActions.all + AlertActions.all + InputActions.all + AppActions.all + ScreenActions.all + AudioActions.all + MediaActions.all + DisplayActions.all + NetActions.all + PhoneActions.all +
            CalendarActions.all + LocationActions.all + FileActions.all + ImageActions.all + ControlActions.all + SystemActions.all + SettingsActions.all + CodeActions.all + DriveActions.all + AiActions.all + CryptoActions.all + FlowrivoActions.all).map(::onNewEnough))
    }
    /** An action made for a newer Android says so instead of reaching for something that isn't there. */
    private fun onNewEnough(d: ActionDef) = if (d.spec.minSdk <= Build.VERSION.SDK_INT) d else ActionDef(d.spec) { fail(tooOld(d.spec.minSdk)) }
}
internal fun tooOld(sdk: Int) = "Needs Android ${if (sdk == 32) "12L" else if (sdk < 32) "${sdk - 19}" else "${sdk - 20}"} or newer"

internal val StepScope.hub: Hub get() = host as Hub
internal val StepScope.ctx: Context get() = (host as Hub).app
internal inline fun <reified T> StepScope.sys(): T = ctx.getSystemService(T::class.java)
internal fun StepScope.need(ok: Boolean, what: Need, text: String) { if (!ok) fail(text, what) }
internal fun StepScope.perm(what: Need, text: String, vararg p: String) = need(ctx.has(*p), what, text)

/** Opens an activity from the background, or says why Android won't allow it. */
internal suspend fun StepScope.open(i: Intent) {
    need(AppState.visible || Settings.canDrawOverlays(ctx), Need.OVERLAY, "Android blocks opening screens from the background until you allow Flowrivo to display over other apps")
    try { withContext(Dispatchers.Main) { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } } catch (e: ActivityNotFoundException) { fail("No app on this phone can open that") }
}
internal fun has(sdk: Int) = Build.VERSION.SDK_INT >= sdk

/** Writes Android settings directly when allowed, or through a shell. */
internal object Sets {
    fun read(c: Context, table: String, name: String): String? = when (table) { "global" -> Settings.Global.getString(c.contentResolver, name); "secure" -> Settings.Secure.getString(c.contentResolver, name); else -> Settings.System.getString(c.contentResolver, name) }
    suspend fun write(s: StepScope, table: String, name: String, value: String) {
        val c = s.ctx
        if (table == "system") {
            s.need(Settings.System.canWrite(c), Need.WRITE_SETTINGS, "Flowrivo isn't allowed to change system settings yet")
            // Android accepts only its own public names here; anything else has to go through a shell.
            if (runCatching { Settings.System.putString(c.contentResolver, name, value) }.getOrDefault(false)) return
        } else if (c.has("android.permission.WRITE_SECURE_SETTINGS") && runCatching { if (table == "global") Settings.Global.putString(c.contentResolver, name, value) else Settings.Secure.putString(c.contentResolver, name, value) }.getOrDefault(false)) return
        val r = try { s.hub.shell.run("settings put $table ${sh(name)} ${sh(value)}") } catch (e: StepFailure) { if (table == "system") s.fail("Android lets only a shell change \"$name\". Connect Shizuku, ADB over Wi-Fi or root in Health check", Need.SHELL) else s.fail("Changing \"$name\" needs secure settings access", Need.SECURE_SETTINGS) }
        if (!r.ok) s.fail(r.err.lines().firstOrNull().orEmpty().ifBlank { "Android refused to change $name" })
    }
}
internal fun StepScope.locationOn() = ctx.getSystemService(android.location.LocationManager::class.java).let { l -> if (has(28)) l.isLocationEnabled else l.isProviderEnabled(android.location.LocationManager.GPS_PROVIDER) || l.isProviderEnabled(android.location.LocationManager.NETWORK_PROVIDER) }
/** 0 is off, 1 satellites only, 2 networks only, 3 both. Before Android 9 the mode is worked out from a list of providers, and only a number written this way changes that list. */
internal suspend fun StepScope.switchLocation(mode: Int) {
    if (has(28)) Sets.write(this, "secure", "location_mode", "$mode")
    else if (ctx.has("android.permission.WRITE_SECURE_SETTINGS")) @Suppress("DEPRECATION") Settings.Secure.putInt(ctx.contentResolver, Settings.Secure.LOCATION_MODE, mode)
    else try { hub.shell.must(listOf("gps" to (mode == 1 || mode == 3), "network" to (mode >= 2)).joinToString("; ") { (p, on) -> "settings put secure location_providers_allowed ${if (on) "+" else "-"}$p" }) } catch (e: StepFailure) { fail("Changing \"location_mode\" needs secure settings access", Need.SECURE_SETTINGS) }
}
/** Quotes a value for the shell. */
internal fun sh(s: String) = "'" + s.replace("'", "'\\''") + "'"
