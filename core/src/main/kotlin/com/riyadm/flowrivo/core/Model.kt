package com.riyadm.flowrivo.core

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.util.UUID

/** Everything a user builds lives in one [Workspace]. It is plain data and serialises to readable JSON. */
@Serializable
data class Workspace(
    val format: Int = CURRENT_FORMAT,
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

    companion object { const val CURRENT_FORMAT = 1 }
}

@Serializable
data class Project(
    val id: String = newId(),
    val name: String,
    val icon: String = "folder",
    val order: Int = 0,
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
)

fun UiNode.walk(): Sequence<UiNode> = sequence { yield(this@walk); children.forEach { yieldAll(it.walk()) } }
fun UiNode.replace(id: String, f: (UiNode) -> UiNode?): UiNode? {
    if (this.id == id) return f(this)
    return copy(children = children.mapNotNull { it.replace(id, f) })
}

fun newId(): String = UUID.randomUUID().toString().replace("-", "").take(12)

val FlowrivoJson = Json {
    prettyPrint = true
    ignoreUnknownKeys = true
    encodeDefaults = false
    classDiscriminator = "kind"
    explicitNulls = false
    coerceInputValues = true
}
