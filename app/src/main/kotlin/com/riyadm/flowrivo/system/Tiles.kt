package com.riyadm.flowrivo.system

import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.drawable.Icon
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import com.riyadm.flowrivo.Hub
import com.riyadm.flowrivo.R
import com.riyadm.flowrivo.core.TileDef
import com.riyadm.flowrivo.core.leaves
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Android lists tiles by class, so each slot is its own small service.
 * They are "active" tiles: Android wakes one when it's tapped or when we ask, not whenever the panel opens. It keeps only three awake,
 * so with four or more of the other kind a tap can get lost, and a change made while the panel is open doesn't show.
 */
abstract class SlotTile(private val slot: Int) : TileService() {
    private var pending: Job? = null
    override fun onStartListening() { awake[slot] = this; draw() }
    override fun onDestroy() { awake.remove(slot, this); super.onDestroy() }
    override fun onTileAdded() { refresh(this, slot) }
    private fun def() = Hub.get.store.now.tiles.firstOrNull { it.slot == slot }
    private fun draw() { val t = qsTile ?: return; val d = def(); t.label = d?.label?.ifBlank { null } ?: getString(R.string.tile_n, slot); if (Build.VERSION.SDK_INT >= 29) t.subtitle = d?.subtitle.orEmpty(); t.state = if (d == null) Tile.STATE_INACTIVE else if (d.active) Tile.STATE_ACTIVE else Tile.STATE_INACTIVE; t.icon = com.riyadm.flowrivo.ui.IconArt.icon(this, d?.icon ?: "bolt"); t.updateTile() }
    override fun onClick() {
        val hub = Hub.get; val d = def()
        val go = {
            if (d?.doubleTaskId != null) { val p = pending; if (p?.isActive == true) { p.cancel(); fire(hub, "double", d.doubleTaskId, d) } else pending = hub.scope.launch { delay(350); fire(hub, "tap", d.taskId, d) } } else fire(hub, "tap", d?.taskId, d)
        }
        if (isLocked && d?.onLockScreen == false) unlockAndRun { go() } else go()
    }
    private fun fire(hub: Hub, kind: String, task: String?, d: TileDef?) {
        hub.signals.tiles.tryEmit(TileEvent(slot, kind)); task?.let { hub.runTask(it, mapOf("tile" to "$slot"), "Tile $slot") }
        if (d?.collapse == true) Access.service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_DISMISS_NOTIFICATION_SHADE.takeIf { Build.VERSION.SDK_INT >= 31 } ?: 1)
    }
    companion object {
        const val SLOTS = 50
        fun component(c: Context, slot: Int) = ComponentName(c.packageName, "com.riyadm.flowrivo.system.Tile$slot")
        private val awake = java.util.concurrent.ConcurrentHashMap<Int, SlotTile>()
        /**
         * A tile that's awake, as right after a tap, draws itself: Android ignores being asked to wake it once more. Any other is woken to do it.
         * Android refuses that for a user who isn't in front, such as a work profile. The tile catches up when it's tapped.
         */
        fun refresh(c: Context, slot: Int) { awake[slot]?.let { t -> android.os.Handler(android.os.Looper.getMainLooper()).post { runCatching { t.draw() } } }; runCatching { requestListeningState(c, component(c, slot)) } }
        fun slotOf(n: ComponentName?) = n?.className?.substringAfter("Tile")?.toIntOrNull()
        /** Slots with something on them, or that a flow is waiting for. */
        private fun inUse(hub: Hub) = hub.store.now.let { w -> w.tiles.map { it.slot }.toSet() + w.flows.filter { it.enabled }.flatMap { it.trigger.leaves() }.filter { it.type == "fl.tile" }.mapNotNull { (it.args["slot"] ?: "1").trim().toIntOrNull() } }
        /** Only slots in use are offered in the system's tile picker. */
        fun expose(c: Context, used: Set<Int>) { val all = used + Hub.orNull?.let(::inUse).orEmpty(); /* An exported app only has the tiles it uses, and asking about any other is an error. */ (1..SLOTS).forEach { s -> runCatching { val n = component(c, s); val want = if (s in all || s == 1) 1 else 2; if (c.packageManager.getComponentEnabledSetting(n) != want) c.packageManager.setComponentEnabledSetting(n, want, 1) } } }
        /** Any change to a tile has to be sent, wherever it came from. All of them once at the start, since older Androids forget how an active tile looked when the phone restarts. */
        fun follow(hub: Hub) = hub.scope.launch { var shown = emptyMap<Int, TileDef>(); hub.store.flow.map { inUse(hub) to it.tiles.associateBy { t -> t.slot } }.distinctUntilChanged().collect { (used, now) -> expose(hub.app, used); (now.keys + shown.keys).filter { now[it] != shown[it] }.forEach { refresh(hub.app, it) }; shown = now } }
    }
}
/**
 * Opens when a tile is held. Only the system may start it: the manifest asks for the permission that quick settings holds.
 * The same intent sent to MainActivity could come from any app, and holding a tile can run a task.
 */
class TileHeldActivity : android.app.Activity() {
    override fun onCreate(b: android.os.Bundle?) {
        super.onCreate(b); val hub = Hub.get
        @Suppress("DEPRECATION") val s = SlotTile.slotOf(intent.getParcelableExtra(Intent.EXTRA_COMPONENT_NAME)); val task = hub.store.now.tiles.firstOrNull { it.slot == s }?.longTaskId
        hub.signals.tiles.tryEmit(TileEvent(s ?: 0, "long"))
        if (task != null) hub.runTask(task, source = "Tile $s, held") else startActivity(com.riyadm.flowrivo.ui.MainActivity.link(this, "tiles"))
        finish()
    }
}
class Tile1 : SlotTile(1)
class Tile2 : SlotTile(2)
class Tile3 : SlotTile(3)
class Tile4 : SlotTile(4)
class Tile5 : SlotTile(5)
class Tile6 : SlotTile(6)
class Tile7 : SlotTile(7)
class Tile8 : SlotTile(8)
class Tile9 : SlotTile(9)
class Tile10 : SlotTile(10)
class Tile11 : SlotTile(11)
class Tile12 : SlotTile(12)
class Tile13 : SlotTile(13)
class Tile14 : SlotTile(14)
class Tile15 : SlotTile(15)
class Tile16 : SlotTile(16)
class Tile17 : SlotTile(17)
class Tile18 : SlotTile(18)
class Tile19 : SlotTile(19)
class Tile20 : SlotTile(20)
class Tile21 : SlotTile(21)
class Tile22 : SlotTile(22)
class Tile23 : SlotTile(23)
class Tile24 : SlotTile(24)
class Tile25 : SlotTile(25)
class Tile26 : SlotTile(26)
class Tile27 : SlotTile(27)
class Tile28 : SlotTile(28)
class Tile29 : SlotTile(29)
class Tile30 : SlotTile(30)
class Tile31 : SlotTile(31)
class Tile32 : SlotTile(32)
class Tile33 : SlotTile(33)
class Tile34 : SlotTile(34)
class Tile35 : SlotTile(35)
class Tile36 : SlotTile(36)
class Tile37 : SlotTile(37)
class Tile38 : SlotTile(38)
class Tile39 : SlotTile(39)
class Tile40 : SlotTile(40)
class Tile41 : SlotTile(41)
class Tile42 : SlotTile(42)
class Tile43 : SlotTile(43)
class Tile44 : SlotTile(44)
class Tile45 : SlotTile(45)
class Tile46 : SlotTile(46)
class Tile47 : SlotTile(47)
class Tile48 : SlotTile(48)
class Tile49 : SlotTile(49)
class Tile50 : SlotTile(50)
