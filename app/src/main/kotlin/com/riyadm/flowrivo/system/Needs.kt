package com.riyadm.flowrivo.system

import android.Manifest
import android.app.NotificationManager
import android.app.role.RoleManager
import android.content.*
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Need
import com.riyadm.flowrivo.core.leaves

/** One place that knows whether each permission is in place, and where to go when it isn't. */
object Needs {
    private fun s(v: Int) = Build.VERSION.SDK_INT >= v
    fun runtime(n: Need): List<String> = when (n) {
        Need.NOTIFICATIONS -> if (s(33)) listOf(Manifest.permission.POST_NOTIFICATIONS) else emptyList()
        Need.LOCATION -> listOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION); Need.BACKGROUND_LOCATION -> if (s(29)) listOf(Manifest.permission.ACCESS_BACKGROUND_LOCATION) else emptyList()
        Need.BLUETOOTH -> if (s(31)) listOf(Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.BLUETOOTH_SCAN) else emptyList(); Need.CAMERA -> listOf(Manifest.permission.CAMERA); Need.MICROPHONE -> listOf(Manifest.permission.RECORD_AUDIO); Need.CONTACTS -> listOf(Manifest.permission.READ_CONTACTS)
        Need.CALENDAR -> listOf(Manifest.permission.READ_CALENDAR, Manifest.permission.WRITE_CALENDAR); Need.CALL_LOG -> listOf(Manifest.permission.READ_CALL_LOG); Need.PHONE -> listOf(Manifest.permission.READ_PHONE_STATE, Manifest.permission.CALL_PHONE, Manifest.permission.ANSWER_PHONE_CALLS); Need.SMS -> listOf(Manifest.permission.SEND_SMS, Manifest.permission.RECEIVE_SMS, Manifest.permission.READ_SMS)
        Need.ACTIVITY -> if (s(29)) listOf(Manifest.permission.ACTIVITY_RECOGNITION) else emptyList(); Need.SENSORS -> listOf(Manifest.permission.BODY_SENSORS); Need.MEDIA -> if (s(33)) listOf(Manifest.permission.READ_MEDIA_IMAGES, Manifest.permission.READ_MEDIA_VIDEO) else listOf(Manifest.permission.READ_EXTERNAL_STORAGE); Need.ALL_FILES -> if (s(30)) emptyList() else listOf(Manifest.permission.READ_EXTERNAL_STORAGE, Manifest.permission.WRITE_EXTERNAL_STORAGE)
        else -> emptyList()
    }
    fun ok(h: Hub, n: Need): Boolean { val c = h.app; return when (n) {
        Need.NOTIFICATIONS -> c.getSystemService(NotificationManager::class.java).areNotificationsEnabled(); Need.OVERLAY -> Settings.canDrawOverlays(c); Need.WRITE_SETTINGS -> Settings.System.canWrite(c); Need.SECURE_SETTINGS -> c.has("android.permission.WRITE_SECURE_SETTINGS") || h.shell.quickRoute() != com.riyadm.flowrivo.shell.Shell.Route.NONE; Need.SHELL -> h.shell.quickRoute() != com.riyadm.flowrivo.shell.Shell.Route.NONE; Need.ROOT -> h.shell.hasSu()
        Need.ACCESSIBILITY -> Access.enabled(c); Need.NOTIFICATION_ACCESS -> Access.notesAllowed(c); Need.USAGE_ACCESS -> FrontApps.canUsage(c); Need.DND_ACCESS -> c.getSystemService(NotificationManager::class.java).isNotificationPolicyAccessGranted; Need.DEVICE_ADMIN -> AdminReceiver.on(c); Need.DEVICE_OWNER -> c.getSystemService(android.app.admin.DevicePolicyManager::class.java).isDeviceOwnerApp(c.packageName)
        Need.EXACT_ALARMS -> h.alarms.canBeExact(); Need.ALL_FILES -> Files.canAll(c); Need.BATTERY -> c.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(c.packageName); Need.INSTALL_APPS -> c.packageManager.canRequestPackageInstalls(); Need.CALL_SCREENING -> s(29) && c.getSystemService(RoleManager::class.java).isRoleHeld(RoleManager.ROLE_CALL_SCREENING); Need.ASSISTANT -> com.riyadm.flowrivo.actions.Assistants.isUs(c); Need.KEYBOARD -> Keyboard.active(c)
        Need.SMS_APP -> android.provider.Telephony.Sms.getDefaultSmsPackage(c) == c.packageName; Need.LOGCAT -> c.has(Manifest.permission.READ_LOGS); Need.VPN -> true; Need.API_KEY -> com.riyadm.flowrivo.actions.Ai.providers.any { h.vault.has("ai.${it.id}") } || h.vault.has("google") || h.prefs.aiBaseUrl.isNotBlank(); Need.HEALTH -> false
        else -> runtime(n).let { it.isEmpty() || c.has(*it.toTypedArray()) }
    } }
    /** Opens the right settings page, or hands runtime permissions to [ask]. */
    fun fix(h: Hub, c: Context, n: Need, ask: (Array<String>) -> Unit) {
        val rt = runtime(n); val me = Uri.parse("package:${c.packageName}")
        if (rt.isNotEmpty()) { val act = c as? android.app.Activity ?: h.signals.activity; val sp = h.app.getSharedPreferences("asked", 0); val again = act != null && sp.getBoolean(n.name, false) && rt.none { act.shouldShowRequestPermissionRationale(it) } && !c.has(*rt.toTypedArray()); sp.edit().putBoolean(n.name, true).apply(); if (again || n == Need.NOTIFICATIONS && !s(33)) open(c, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, me)) else ask(rt.toTypedArray()); return }
        val i: Intent = when (n) {
            Need.NOTIFICATIONS -> Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, c.packageName); Need.OVERLAY -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, me); Need.WRITE_SETTINGS -> Intent(Settings.ACTION_MANAGE_WRITE_SETTINGS, me)
            Need.ACCESSIBILITY -> Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).apply { val k = ComponentName(c, Access::class.java).flattenToString(); putExtra(":settings:fragment_args_key", k); putExtra(":settings:show_fragment_args", android.os.Bundle().apply { putString(":settings:fragment_args_key", k) }) }
            Need.NOTIFICATION_ACCESS -> if (s(30)) Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, ComponentName(c, NoteListener::class.java).flattenToString()) else Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)
            Need.USAGE_ACCESS -> Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS, me); Need.DND_ACCESS -> Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS); Need.DEVICE_ADMIN -> Intent(android.app.admin.DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).putExtra(android.app.admin.DevicePolicyManager.EXTRA_DEVICE_ADMIN, AdminReceiver.name(c)).putExtra(android.app.admin.DevicePolicyManager.EXTRA_ADD_EXPLANATION, "Lets your flows lock the screen and notice wrong unlock attempts.")
            Need.EXACT_ALARMS -> if (s(31)) Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM, me) else return; Need.ALL_FILES -> Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, me); Need.BATTERY -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, me); Need.INSTALL_APPS -> Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, me)
            Need.CALL_SCREENING -> if (s(29)) { val a = h.signals.activity; val r = c.getSystemService(RoleManager::class.java).createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING); if (a != null) { a.startActivityForResult(r, 9); return } else r } else return
            Need.ASSISTANT -> Intent(Settings.ACTION_VOICE_INPUT_SETTINGS); Need.KEYBOARD -> if (c.getSystemService(android.view.inputmethod.InputMethodManager::class.java).enabledInputMethodList.any { it.packageName == c.packageName }) { c.getSystemService(android.view.inputmethod.InputMethodManager::class.java).showInputMethodPicker(); return } else Intent(Settings.ACTION_INPUT_METHOD_SETTINGS)
            else -> return
        }
        open(c, i)
    }
    private fun open(c: Context, i: Intent) { runCatching { c.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.recoverCatching { c.startActivity(Intent(i.action).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }.recoverCatching { c.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${c.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }
    /** Sideloaded apps start with these locked until "Allow restricted settings" is chosen. */
    val restricted = setOf(Need.ACCESSIBILITY, Need.NOTIFICATION_ACCESS, Need.DEVICE_ADMIN, Need.OVERLAY, Need.USAGE_ACCESS)
    fun used(h: Hub): Map<Need, List<String>> { val m = LinkedHashMap<Need, MutableList<String>>(); h.store.now.tasks.forEach { t -> t.steps.filter { it.enabled }.forEach { s -> h.actions.find(s.type)?.spec?.needs?.forEach { m.getOrPut(it) { ArrayList() }.add(t.name) } } }; h.store.now.flows.filter { it.enabled }.forEach { f -> f.trigger.leaves().forEach { l -> h.triggers.find(l.type)?.spec?.needs?.forEach { m.getOrPut(it) { ArrayList() }.add(f.name) } } }; return m.mapValues { it.value.distinct() } }
}
