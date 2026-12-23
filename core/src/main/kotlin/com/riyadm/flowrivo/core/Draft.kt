package com.riyadm.flowrivo.core

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.*

/** What an assistant proposed. It's only a proposal: nothing here is saved or can run until somebody accepts it. */
@Serializable
data class Draft(
    val flow: FlowDef? = null, val task: TaskDef, /** Runs when the triggers stop holding. */ val after: TaskDef? = null, val summary: String = "",
    /** What this version does differently from the one before. */
    val changed: String = "",
    /** Things that were asked for and don't exist, so they were left out. */
    val dropped: List<String> = emptyList(),
)

/** One round of the conversation: what somebody said, and the draft that came of it. */
@Serializable data class DraftTurn(val said: String, val draft: Draft)

/** The words that go to an assistant, and a careful reading of what comes back. */
object DraftText {
    const val RULES = "You build automations for an Android app. Reply with one JSON object only, no prose, no code fences: {\"name\":string,\"summary\":string,\"triggers\":[{\"type\":triggerId,\"args\":{},\"not\":boolean?}],\"any\":boolean,\"steps\":[{\"type\":actionId,\"args\":{},\"if\":string?}],\"after\":[same as steps]?,\"restore\":boolean?,\"changed\":string?}. " +
        "Every arg value is a string. \"if\" is a condition such as \"%BATT < 20\". Blocks use flow.if (with \"if\"), flow.else, flow.endif, flow.for, flow.endfor. Variables look like %name; built-ins include %BATT %TIME %DATE %SSID %WIFI %APP. Use only ids from the lists. Leave triggers empty when the user only wants a task. " +
        "All triggers must hold together unless \"any\" is true, and \"not\" turns a STATE around. \"after\" runs when STATE triggers stop holding, and \"restore\" puts volumes, brightness and Do Not Disturb back by itself then. " +
        "\"summary\" says in one plain sentence what it does. When the user asks for a change, send the whole object again: keep everything they didn't mention exactly as it was, and say in \"changed\" what is different."

    fun catalog(actions: Collection<ActionSpec>, triggers: Collection<TriggerSpec>) = buildString {
        fun args(l: List<Field>) = l.filter { !it.advanced }.joinToString(", ") { f -> f.key + if (f.choices.isNotEmpty()) "(" + f.choices.joinToString("/") { it.id } + ")" else "" }
        append("ACTIONS (id | title | args)\n"); actions.forEach { append(it.id).append(" | ").append(it.title).append(" | ").append(args(it.fields)).append('\n') }
        append("TRIGGERS (id | title | kind | args)\n"); triggers.forEach { append(it.id).append(" | ").append(it.title).append(" | ").append(it.kind).append(" | ").append(args(it.fields)).append('\n') }
    }

    /** The conversation so far, as it's sent again with each new request. The answers are our own reading of them, so what the assistant sees is what was on the screen. */
    fun history(turns: List<DraftTurn>): List<Pair<String, String>> = turns.flatMap { listOf("user" to it.said, "assistant" to write(it.draft)) }

    /** The same form the answers come in. */
    fun write(d: Draft): String {
        fun args(m: Map<String, String>) = JsonObject(m.mapValues { JsonPrimitive(it.value) })
        fun steps(t: TaskDef) = JsonArray(t.steps.map { s -> JsonObject(buildMap { put("type", JsonPrimitive(s.type)); put("args", args(s.args)); s.cond?.let { put("if", JsonPrimitive(CondText.write(it))) } }) })
        return JsonObject(buildMap {
            put("name", JsonPrimitive(d.task.name)); put("summary", JsonPrimitive(d.summary))
            put("triggers", JsonArray(d.flow?.trigger?.leaves().orEmpty().map { l -> JsonObject(buildMap { put("type", JsonPrimitive(l.type)); put("args", args(l.args)); if (l.invert) put("not", JsonPrimitive(true)) }) })); put("any", JsonPrimitive(d.flow?.trigger?.mode == GroupMode.ANY))
            put("steps", steps(d.task)); d.after?.let { put("after", steps(it)) }; if (d.flow?.restoreOnExit == true) put("restore", JsonPrimitive(true))
        }).toString()
    }

    /** Takes only what exists here: known actions and triggers, fields they have, options they offer, blocks that close. */
    fun read(answer: String, action: (String) -> ActionSpec?, trigger: (String) -> TriggerSpec?): Draft {
        val j = runCatching { Json.parseToJsonElement(answer.substring(answer.indexOf('{'), answer.lastIndexOf('}') + 1)).jsonObject }.getOrElse { throw StepFailure("The AI's answer couldn't be read. Try describing it differently") }
        val bad = LinkedHashSet<String>()
        fun text(e: JsonElement?): String = when (e) { null, JsonNull -> ""; is JsonPrimitive -> e.content; is JsonArray -> e.joinToString(",") { text(it) }; is JsonObject -> e.toString() }
        fun list(k: String) = (j[k] as? JsonArray).orEmpty().mapNotNull { it as? JsonObject }
        fun args(o: JsonObject, title: String, fields: List<Field>): Map<String, String> = (o["args"] as? JsonObject).orEmpty().mapNotNull { (k, e) ->
            val f = fields.firstOrNull { it.key == k }; val v = text(e)
            when {
                f == null -> { if (v.isNotBlank()) bad += "$title: $k"; null }
                f.type == FieldType.CHOICE && '%' !in v -> f.choices.firstOrNull { it.id.equals(v.trim(), true) || it.label.equals(v.trim(), true) }?.let { k to it.id } ?: run { if (v.isNotBlank()) bad += "$title: ${f.label} \"$v\""; null }
                f.type == FieldType.SWITCH && '%' !in v -> k to truthy(v).toString()
                else -> k to v
            }
        }.toMap()
        fun steps(k: String) = whole(list(k).mapNotNull { o ->
            val t = text(o["type"]).trim(); val spec = action(t); if (spec == null) { bad += t.ifEmpty { "a step without a name" }; return@mapNotNull null }
            Step(type = t, args = args(o, spec.title, spec.fields), cond = CondText.parse(text(o["if"])))
        })
        val on = list("triggers").mapNotNull { o ->
            val t = text(o["type"]).trim(); val spec = trigger(t); if (spec == null) { bad += t.ifEmpty { "a trigger without a name" }; return@mapNotNull null }
            TriggerNode.Leaf(type = t, args = args(o, spec.title, spec.fields), invert = spec.kind == TriggerKind.STATE && truthy(text(o["not"])))
        }
        val steps = steps("steps"); if (steps.isEmpty()) throw StepFailure("The AI couldn't build that. Try describing it differently")
        val name = text(j["name"]).trim().ifEmpty { "New task" }.take(60); val summary = text(j["summary"]).trim(); val task = TaskDef(name = name, steps = steps, note = summary)
        val lasts = on.isNotEmpty() && on.all { trigger(it.type)?.kind == TriggerKind.STATE }; val end = steps("after")
        if (end.isNotEmpty() && !lasts) bad += "steps for when it ends, since this only happens at one moment"
        val after = if (end.isEmpty() || !lasts) null else TaskDef(name = "$name, after", steps = end)
        val flow = if (on.isEmpty()) null else FlowDef(name = name, trigger = TriggerNode.Group(mode = if (truthy(text(j["any"]))) GroupMode.ANY else GroupMode.ALL, children = on), enterTaskId = task.id, exitTaskId = after?.id, restoreOnExit = lasts && truthy(text(j["restore"])), enabled = false, needsReview = true)
        return Draft(flow, task, after, summary, text(j["changed"]).trim(), bad.toList())
    }

    /** Closes blocks that were left open and drops ends and branches that belong to nothing. */
    private fun whole(l: List<Step>): List<Step> {
        val open = ArrayDeque<String>(); val out = ArrayList<Step>()
        l.forEach { s ->
            val fits = when (s.type) {
                Blocks.IF, Blocks.FOR -> { open.addLast(s.type); true }
                Blocks.ELSE -> open.lastOrNull() == Blocks.IF
                Blocks.END_IF -> open.lastOrNull() == Blocks.IF && open.removeLast() == Blocks.IF
                Blocks.END_FOR -> open.lastOrNull() == Blocks.FOR && open.removeLast() == Blocks.FOR
                Blocks.BREAK, Blocks.CONTINUE -> Blocks.FOR in open
                else -> true
            }
            if (fits) out += s
        }
        while (open.isNotEmpty()) out += Step(type = if (open.removeLast() == Blocks.IF) Blocks.END_IF else Blocks.END_FOR)
        return out
    }
}
