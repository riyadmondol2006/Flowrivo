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

    private inner class P<T>(val def: T) : ReadWriteProperty<Any?, T> {
        @Suppress("UNCHECKED_CAST")
        override fun getValue(thisRef: Any?, property: KProperty<*>): T = when (def) {
            is Boolean -> sp.getBoolean(property.name, def); is Int -> sp.getInt(property.name, def); is Long -> sp.getLong(property.name, def)
            is String -> sp.getString(property.name, def); is Set<*> -> sp.getStringSet(property.name, def as Set<String>)
            else -> error("Unsupported preference type")
        } as T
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
    var lockApp by P(false)
    var haptics by P(true)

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
    var sensorsWhenOff by P(false)
    var shakeLevel by P(3)

    // Runs
    var logRuns by P(true)
    var keepRuns by P(200)
    var safeModeUntil by P(0L)
    var crashTimes by P("")

    // Access
    var allowExternal by P(false)
    var webUi by P(false)
    var webUiPort by P(8765)
    var webUiToken by P("")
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
    fun put(key: String, value: String): Boolean {
        val cur = sp.all[key]
        sp.edit { when (cur) { is Boolean -> putBoolean(key, value.toBoolean()); is Int -> putInt(key, value.toIntOrNull() ?: return false); is Long -> putLong(key, value.toLongOrNull() ?: return false); is Set<*> -> return false; else -> putString(key, value) } }
        version.value++
        return true
    }
}
