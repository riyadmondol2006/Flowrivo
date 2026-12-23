package com.riyadm.flowrivo.engine

import android.content.Context
import android.content.Intent
import android.os.PowerManager
import android.os.SystemClock
import com.riyadm.flowrivo.system.broadcasts
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.withTimeoutOrNull

/** How often to look around for places, networks, devices and towers. With the screen off that's less often, and the phone is woken for it. */
object Pace {
    fun lit(c: Context): Flow<Boolean> { val pm = c.getSystemService(PowerManager::class.java); return merge(flowOf(Unit), c.broadcasts(Intent.ACTION_SCREEN_ON, Intent.ACTION_SCREEN_OFF).map { }).map { pm.isInteractive }.distinctUntilChanged() }
    /** The longer of the two, because nobody wants more checks with the screen off than with it on. */
    fun off(onMs: Long, offMs: Long) = maxOf(onMs, offMs)
    /**
     * Milliseconds until the next look. With the screen off, everything that looks around does so at the same round moments,
     * so the phone wakes up once for all of it. [since] is the time that has passed since the last look, [clock] the time of day.
     */
    fun left(lit: Boolean, since: Long, onMs: Long, offMs: Long, clock: Long): Long = if (lit) (onMs - since).coerceAtLeast(0) else off(onMs, offMs).let { it - clock % it }
}

/** Waits until it's time to look again. Turning the screen on makes a look that's overdue happen at once. */
internal suspend fun TriggerScope.rest(key: String, sec: Int) {
    val began = SystemClock.elapsedRealtime()
    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    Pace.lit(ctx).transformLatest { lit ->
        val now = System.currentTimeMillis(); val left = Pace.left(lit, SystemClock.elapsedRealtime() - began, sec * 1000L, hub.prefs.offCheckSec * 1000L, now)
        // A plain delay stands still while the phone sleeps. The alarm wakes it, and the lock leaves time for a scan to answer.
        if (lit) delay(left) else { withTimeoutOrNull(left + 1_000) { hub.alarms.until("look.$key.${leaf.id}", now + left) }; hub.awake("look", 20_000) }
        emit(Unit)
    }.first()
}
/** Emits whenever the answer changes, looking every [sec] seconds with the screen on. */
internal fun TriggerScope.paced(key: String, sec: Int, f: suspend () -> Signal): Flow<Signal> = flow { while (true) { emit(f()); rest(key, sec) } }.distinctUntilChanged()
