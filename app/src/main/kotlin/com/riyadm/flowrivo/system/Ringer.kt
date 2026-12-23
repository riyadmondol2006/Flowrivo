package com.riyadm.flowrivo.system

import android.annotation.SuppressLint
import android.content.Context
import android.media.AudioManager
import android.telephony.TelephonyManager
import com.riyadm.flowrivo.Hub
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Hushes one call. Only the phone app may do that directly, so the ring volume is muted instead and comes back when the ringing is over. What it was is written down, in case Flowrivo is closed in between. */
object Ringer {
    private fun notes(c: Context) = c.getSharedPreferences("ringer", Context.MODE_PRIVATE)
    private fun audio(c: Context) = c.getSystemService(AudioManager::class.java)
    @SuppressLint("MissingPermission") @Suppress("DEPRECATION") fun ringing(c: Context) = runCatching { c.getSystemService(TelephonyManager::class.java).callState == TelephonyManager.CALL_STATE_RINGING }.getOrDefault(false)

    @SuppressLint("ApplySharedPref") fun hush(hub: Hub) {
        val am = audio(hub.app); if (am.isStreamMute(AudioManager.STREAM_RING)) return
        notes(hub.app).edit().putInt("mode", am.ringerMode).commit()
        try { am.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_MUTE, 0) } catch (e: SecurityException) { notes(hub.app).edit().clear().apply(); throw e }
        restore(hub)
    }
    /** Waits for the ringing to end and puts the ringer back. Does nothing when no call was hushed. */
    fun restore(hub: Hub) {
        val n = notes(hub.app); if (!n.contains("mode")) return
        hub.scope.launch {
            while (ringing(hub.app)) delay(400)
            val am = audio(hub.app); val was = n.getInt("mode", AudioManager.RINGER_MODE_NORMAL)
            runCatching { am.adjustStreamVolume(AudioManager.STREAM_RING, AudioManager.ADJUST_UNMUTE, 0) }
            runCatching { if (am.ringerMode != was) am.ringerMode = was }
            n.edit().clear().apply()
        }
    }
}
