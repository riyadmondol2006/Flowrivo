package com.riyadm.flowrivo.system

import android.content.ComponentName
import android.content.pm.PackageManager
import android.nfc.NdefMessage
import android.nfc.NdefRecord
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.core.Workspace
import com.riyadm.flowrivo.core.leaves
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

/**
 * Tags that hold a web address, text or an app's name belong to other apps, so Android asks who should have them once a second app
 * wants them. Flowrivo is among those only while a flow that's switched on waits for a tag. Nobody else ever gets to see that question.
 */
object TagDoor {
    fun open(w: Workspace, running: Boolean) = running && w.flows.any { f -> f.enabled && f.trigger.leaves().any { it.type == "net.nfc_tag" } }

    fun follow(hub: Hub) = hub.scope.launch {
        combine(hub.store.flow, hub.prefs.version) { w, _ -> open(w, hub.prefs.engineOn) }.distinctUntilChanged().collect { on ->
            // An exported app without tag triggers doesn't have this part at all.
            runCatching {
                val pm = hub.app.packageManager; val me = ComponentName(hub.app.packageName, "com.riyadm.flowrivo.NfcAny"); val want = if (on) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DEFAULT
                if (pm.getComponentEnabledSetting(me) != want) pm.setComponentEnabledSetting(me, want, PackageManager.DONT_KILL_APP)
            }
        }
    }

    /** What a tag says: its address, its text, or the package name of the app it starts. */
    fun content(m: NdefMessage?): String { val r = m?.records?.firstOrNull() ?: return ""; return app(r.tnf, r.type, r.payload) ?: r.toUri()?.toString() ?: text(r.tnf, r.type, r.payload) }
    internal fun app(tnf: Short, type: ByteArray, payload: ByteArray) = if (tnf == NdefRecord.TNF_EXTERNAL_TYPE && String(type) == "android.com:pkg") String(payload) else null
    /** Text starts with the length of its language code, then the code. */
    internal fun text(tnf: Short, type: ByteArray, payload: ByteArray): String {
        if (tnf != NdefRecord.TNF_WELL_KNOWN || String(type) != "T" || payload.isEmpty()) return String(payload)
        val from = 1 + (payload[0].toInt() and 63); if (from > payload.size) return ""
        return String(payload, from, payload.size - from, if (payload[0].toInt() and 128 == 0) Charsets.UTF_8 else Charsets.UTF_16)
    }
}
