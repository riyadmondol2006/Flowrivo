package com.riyadm.flowrivo.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import kotlinx.coroutines.flow.MutableStateFlow
import kotlin.properties.ReadWriteProperty
import kotlin.reflect.KProperty

/** App settings. Secrets such as API keys go through [Vault] instead. */
class Prefs(ctx: Context) {
    private val sp: SharedPreferences = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    /** Bumps on every change so screens can recompose. */
    val version = MutableStateFlow(0)

    /** Every setting's default, which also says what type it is. A setting nobody has touched isn't in [sp] at all. */
    private val known = HashMap<String, Any?>()

    private inner class P<T>(val def: T) : ReadWriteProperty<Any?, T> {
        operator fun provideDelegate(thisRef: Any?, property: KProperty<*>): P<T> { known[property.name] = def; return this }
        /** A value stored with the wrong type reads as the default. Throwing here would stop the app from ever opening again. */
        @Suppress("UNCHECKED_CAST")
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = try { when (def) {
            is Boolean -> sp.getBoolean(property.name, def); is Int -> sp.getInt(property.name, def); is Long -> sp.getLong(property.name, def)
            is String -> sp.getString(property.name, def); is Set<*> -> sp.getStringSet(property.name, def as Set<String>)
            else -> error("Unsupported preference type")
        } as T } catch (e: ClassCastException) { def }
        @Suppress("UNCHECKED_CAST")
        override fun setValue(thisRef: Any?, property: KProperty<*>, value: T) {
            sp.edit { when (value) { is Boolean -> putBoolean(property.name, value); is Int -> putInt(property.name, value); is Long -> putLong(property.name, value); is String -> putString(property.name, value); is Set<*> -> putStringSet(property.name, value as Set<String>) } }
            version.value++
        }
    }

    // General
    var engineOn by P(true)
    var onboarded by P(false)
    var theme by P("system")
    var dynamicColor by P(false)
    var amoled by P(false)
    var startOnBoot by P(true)
    var lastProject by P("home")
    /** How the lists are sorted: order, name or recent. */
    var sortBy by P("order")
    var lockApp by P(false)

    // Updates
    var updateCheck by P(true)
    var updateLast by P(0L)
    /** The version a notification has already told about, and the one being installed. */
    var updateTold by P("")
    var updateTo by P("")
    /** Debug builds only: where to look instead of GitHub. */
    var updateFrom by P("")

    // Notification
    var notifyActiveFlows by P(true)
    var notifyErrors by P(true)
    var notificationTasks by P("")

    // Monitoring
    var appCheck by P("auto")
    var appCheckMs by P(1500)
    var reliableAlarms by P(false)
    var wifiScanSec by P(120)
    var btScanSec by P(120)
    var cellCheckSec by P(120)
    var locationSec by P(120)
    /** With the screen off, all four of these wait at least this long. The original waits ten minutes, so this misses nothing it would notice. */
    var offCheckSec by P(300)

    // Runs
    var logRuns by P(true)
    var keepRuns by P(200)
    var safeModeUntil by P(0L)
    var crashTimes by P("")

    // Access
    var allowExternal by P(false)
    var webUi by P(false)
    var webUiPort by P(8765)
    /** Whoever has this can run anything, so it's encrypted. The settings file goes into Android's cloud backup as it is. */
    private val vault = Vault(ctx)
    private var token: String? = null
    var webUiToken: String
        @Synchronized get() = token ?: (vault.get("webui") ?: sp.getString("webUiToken", null)?.also(::keepToken).orEmpty()).also { token = it }
        @Synchronized set(v) { token = v; keepToken(v); version.value++ }
    private fun keepToken(v: String) { if (runCatching { vault.put("webui", v) }.isSuccess) sp.edit { remove("webUiToken") } }
    var httpPortHint by P(1821)
    var adbEnabled by P(false)
    var adbHost by P("localhost")
    var adbPort by P(5555)

    // Backup
    var autoBackup by P(true)
    var backupFolder by P("")
    var lastBackup by P(0L)
    var keepBackups by P(14)

    // AI
    var aiProvider by P("anthropic")
    var aiModel by P("")
    var aiBaseUrl by P("")

    // Home / MQTT
    var mqttHost by P("")
    var mqttPort by P(1883)
    var mqttUser by P("")
    var mqttTls by P(false)
    var googleClientId by P("")

    var shortcutTasks by P("")
    var runsOnMark by P("")

    fun raw(): Map<String, *> = sp.all
    fun knows(key: String) = key in known
    fun put(key: String, value: String): Boolean {
        val v = readPref(known[key], value) ?: return false
        sp.edit { when (v) { is Boolean -> putBoolean(key, v); is Int -> putInt(key, v); is Long -> putLong(key, v); else -> putString(key, v as String) } }
        version.value++
        return true
    }
}

/** Reads [text] as the type of [like], or null when it doesn't fit or there's no such setting. */
internal fun readPref(like: Any?, text: String): Any? = when (like) {
    is Boolean -> when (text.trim().lowercase()) { "true", "on", "yes", "1" -> true; "false", "off", "no", "0" -> false; else -> null }
    is Int -> text.trim().toIntOrNull(); is Long -> text.trim().toLongOrNull(); is String -> text
    else -> null
}
