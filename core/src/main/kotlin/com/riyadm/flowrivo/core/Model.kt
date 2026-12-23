package com.riyadm.flowrivo.core

import kotlinx.serialization.EncodeDefault
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** Everything a user builds lives in one [Workspace]. It is plain data and serialises to readable JSON. */
@OptIn(kotlinx.serialization.ExperimentalSerializationApi::class)
@Serializable
data class Workspace(
    // Always written down. A file without it would pass for the newest format once there is a second one.
    @EncodeDefault val format: Int = CURRENT_FORMAT,
    val projects: List<Project> = listOf(Project(id = Project.DEFAULT_ID, name = "Home", icon = "home")),
    val flows: List<FlowDef> = emptyList(),
    val tasks: List<TaskDef> = emptyList(),
    val screens: List<ScreenDef> = emptyList(),
    val tiles: List<TileDef> = emptyList(),
) {
    fun task(id: String?) = tasks.firstOrNull { it.id == id }
    fun taskByName(name: String) = tasks.firstOrNull { it.name.equals(name, ignoreCase = true) }
    fun findTask(ref: String) = task(ref) ?: taskByName(ref)
    fun flow(id: String?) = flows.firstOrNull { it.id == id }
    fun findFlow(ref: String) = flow(ref) ?: flows.firstOrNull { it.name.equals(ref, ignoreCase = true) }
    fun screen(ref: String) = screens.firstOrNull { it.id == ref } ?: screens.firstOrNull { it.name.equals(ref, ignoreCase = true) }

    /**
     * Applies the change that turned [from] into [to] on top of this workspace, and keeps whatever else has changed since.
     * Undo needs it: a task may have switched a flow or updated a tile after the edit being undone.
     */
    fun replay(from: Workspace, to: Workspace): Workspace {
        if (this == from) return to
        fun <T : Any> merge(now: List<T>, a: List<T>, b: List<T>, key: (T) -> Any, mix: (now: T, was: T, want: T) -> T = { _, _, w -> w }): List<T> {
            if (a == b) return now
            val was = a.associateBy(key); val want = b.associateBy(key)
            val out = now.mapNotNullTo(ArrayList()) { x -> val k = key(x); val o = was[k]; val n = want[k]; if (o == n) x else if (o != null && n != null) mix(x, o, n) else n }
            b.forEachIndexed { i, x ->
                if (was[key(x)] == x || out.any { key(it) == key(x) }) return@forEachIndexed
                val before = b.getOrNull(i - 1)?.let { p -> out.indexOfFirst { key(it) == key(p) } } ?: -1
                out.add(if (i > 0 && before < 0) out.size else before + 1, x)
            }
            if (a.map(key) == b.map(key) || was.keys != want.keys) return out
            val place = b.withIndex().associate { (i, x) -> key(x) to i }
            return out.sortedBy { place[key(it)] ?: Int.MAX_VALUE }
        }
        return copy(
            projects = merge(projects, from.projects, to.projects, { it.id }),
            flows = merge(flows, from.flows, to.flows, { it.id }) { x, o, n -> if (o.enabled == n.enabled) n.copy(enabled = x.enabled) else n },
            tasks = merge(tasks, from.tasks, to.tasks, { it.id }),
            screens = merge(screens, from.screens, to.screens, { it.id }),
            tiles = merge(tiles, from.tiles, to.tiles, { it.slot }),
        )
    }

    companion object { const val CURRENT_FORMAT = 1 }
}

@Serializable
data class Project(
    val id: String = newId(),
    val name: String,
    val icon: String = "folder",
    val order: Int = 0,
    val note: String = "",
    /** Opens only with a fingerprint or the phone's PIN. */
    val locked: Boolean = false,
) {
    companion object { const val DEFAULT_ID = "home" }
}

/** "When these triggers hold, run this task; when they stop holding, run that one." */
@Serializable
data class FlowDef(
    val id: String = newId(),
    val name: String,
    val projectId: String = Project.DEFAULT_ID,
    val enabled: Boolean = true,
    val trigger: TriggerNode.Group = TriggerNode.Group(),
    val enterTaskId: String? = null,
    val exitTaskId: String? = null,
    val cooldownSec: Int = 0,
    val maxRuns: Int = 0,
    val priority: Int = 5,
    val askFirst: Boolean = false,
    val restoreOnExit: Boolean = false,
    /** Its tasks run one after the other: the one at the end waits for the one at the start, however long that takes. */
    val inOrder: Boolean = true,
    /** Runs the exit task when Flowrivo starts and the triggers don't hold, so a restart can't leave things half set. */
    val exitOnStart: Boolean = false,
    val logRuns: Boolean = true,
    val needsReview: Boolean = false,
    val tags: List<String> = emptyList(),
    val note: String = "",
    val order: Int = 0,
)

@Serializable
enum class GroupMode { ALL, ANY, ONE, NONE }

@Serializable
sealed interface TriggerNode {
    val id: String

    @Serializable @SerialName("group")
    data class Group(
        override val id: String = newId(),
        val mode: GroupMode = GroupMode.ALL,
        val children: List<TriggerNode> = emptyList(),
    ) : TriggerNode

    @Serializable @SerialName("trigger")
    data class Leaf(
        override val id: String = newId(),
        val type: String,
        val args: Map<String, String> = emptyMap(),
        val invert: Boolean = false,
        /** The state must hold this long before it counts, so a flapping signal never fires. */
        val holdSec: Int = 0,
    ) : TriggerNode
}

fun TriggerNode.leaves(): List<TriggerNode.Leaf> = when (this) {
    is TriggerNode.Leaf -> listOf(this)
    is TriggerNode.Group -> children.flatMap { it.leaves() }
}

@Serializable
enum class Collision { SKIP_NEW, STOP_OLD, PARALLEL, QUEUE }

@Serializable
data class TaskDef(
    val id: String = newId(),
    val name: String,
    val projectId: String = Project.DEFAULT_ID,
    val icon: String = "bolt",
    val steps: List<Step> = emptyList(),
    val params: List<ParamDef> = emptyList(),
    val collision: Collision = Collision.SKIP_NEW,
    val priority: Int = 5,
    val keepAwake: Boolean = false,
    /** Listed in the action picker next to the built-in actions. */
    val asAction: Boolean = false,
    val errorTaskId: String? = null,
    /** Shows a quiet notification with a stop button for as long as it runs. */
    val showRunning: Boolean = false,
    /** No notification when it fails, whatever the setting for all tasks says. */
    val quietErrors: Boolean = false,
    val tags: List<String> = emptyList(),
    val note: String = "",
    val order: Int = 0,
)

@Serializable
data class ParamDef(
    val name: String,
    val label: String = name,
    val type: String = "text",
    val default: String = "",
    val required: Boolean = false,
    /** Whoever imports the task gets asked for it, such as an address or a room of their own. */
    val ask: Boolean = false,
)

@Serializable
enum class ErrorMode { STOP, CONTINUE, RETRY, RUN_TASK }

@Serializable
data class OnError(
    val mode: ErrorMode = ErrorMode.STOP,
    val retries: Int = 2,
    val delayMs: Long = 1000,
    val taskId: String? = null,
)

@Serializable
data class Step(
    val id: String = newId(),
    val type: String,
    val args: Map<String, String> = emptyMap(),
    val cond: Cond? = null,
    val label: String = "",
    /** A colour for the label, or empty for the usual one. */
    val labelColor: String = "",
    val enabled: Boolean = true,
    val onError: OnError = OnError(),
    val breakpoint: Boolean = false,
)

@Serializable
enum class Op(val symbol: String, val label: String, val unary: Boolean = false) {
    MATCHES("~", "matches"),
    NOT_MATCHES("!~", "doesn't match"),
    EQ("=", "equals"),
    NEQ("≠", "doesn't equal"),
    LT("<", "is less than"),
    GT(">", "is more than"),
    LTE("≤", "is at most"),
    GTE("≥", "is at least"),
    CONTAINS("has", "contains"),
    REGEX("~R", "matches regex"),
    NOT_REGEX("!~R", "doesn't match regex"),
    SET("set", "is set", true),
    NOT_SET("unset", "isn't set", true),
    EVEN("even", "is even", true),
    ODD("odd", "is odd", true),
}

@Serializable
sealed interface Cond {
    @Serializable @SerialName("test")
    data class Test(val left: String = "", val op: Op = Op.EQ, val right: String = "") : Cond

    @Serializable @SerialName("group")
    data class Group(val mode: GroupMode = GroupMode.ALL, val items: List<Cond> = emptyList()) : Cond
}

/** A quick settings tile bound to one of the app's tile services. */
@Serializable
data class TileDef(
    val slot: Int,
    val label: String = "",
    val subtitle: String = "",
    val icon: String = "bolt",
    val taskId: String? = null,
    val longTaskId: String? = null,
    val doubleTaskId: String? = null,
    val active: Boolean = false,
    val onLockScreen: Boolean = true,
    val collapse: Boolean = false,
)

@Serializable
enum class ScreenMode { FULLSCREEN, DIALOG, OVERLAY, SHEET, WIDGET, DREAM }

@Serializable
data class ScreenDef(
    val id: String = newId(),
    val name: String,
    val projectId: String = Project.DEFAULT_ID,
    val root: UiNode = UiNode(type = "column"),
    val mode: ScreenMode = ScreenMode.DIALOG,
    val note: String = "",
    val order: Int = 0,
)

/** One element of a user-designed screen or widget. */
@Serializable
data class UiNode(
    val id: String = newId(),
    val type: String,
    val name: String = "",
    val props: Map<String, String> = emptyMap(),
    val events: Map<String, UiEvent> = emptyMap(),
    val children: List<UiNode> = emptyList(),
)

@Serializable
data class UiEvent(
    val taskId: String? = null,
    val command: String = "",
    val setVar: String = "",
    val setValue: String = "",
    val close: Boolean = false,
    /** Only when the value fits this pattern, such as `back/volume_up` for a key. */
    val only: String = "",
    /** Nothing else comes of it: the phone never sees the key, the link isn't followed. */
    val hold: Boolean = false,
)

fun UiNode.walk(): Sequence<UiNode> = sequence { yield(this@walk); children.forEach { yieldAll(it.walk()) } }
fun UiNode.replace(id: String, f: (UiNode) -> UiNode?): UiNode? {
    if (this.id == id) return f(this)
    return copy(children = children.mapNotNull { it.replace(id, f) })
}

/** Whether an id is safe to use in a file name or a link. Ours always are, but a shared file can hold anything. */
fun isPlainId(id: String) = id.length in 1..64 && id.all { it in 'a'..'z' || it in 'A'..'Z' || it in '0'..'9' || it == '-' || it == '_' }
fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

val FlowrivoJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = false
    classDiscriminator = "kind"
    explicitNulls = false
    coerceInputValues = true
}
