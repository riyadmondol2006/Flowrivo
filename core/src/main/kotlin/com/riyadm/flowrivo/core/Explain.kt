package com.riyadm.flowrivo.core

/** Turns specs and arguments into short sentences for lists, previews and logs. */
object Explain {
    fun value(f: Field, raw: String, names: (FieldType, String) -> String? = { _, _ -> null }): String = when (f.type) {
        FieldType.CHOICE -> f.choices.firstOrNull { it.id == raw }?.label ?: raw
        FieldType.SWITCH -> if (truthy(raw)) "on" else "off"
        FieldType.DAYS -> days(raw)
        FieldType.VARIABLE -> if (raw.isBlank()) "" else "%" + cleanName(raw)
        else -> names(f.type, raw) ?: raw
    }

    /** The one or two arguments that say most about a step. */
    fun args(fields: List<Field>, args: Map<String, String>, names: (FieldType, String) -> String? = { _, _ -> null }, limit: Int = 3): String {
        fun visible(f: Field) = f.showIf?.let { (k, v) -> (args[k] ?: fields.firstOrNull { it.key == k }?.default.orEmpty()) in v } ?: true
        return fields.asSequence().filter(::visible)
            .filter { f -> val a = args[f.key]; !a.isNullOrBlank() && (a != f.default || f.required || f.type == FieldType.CHOICE && !f.advanced) }
            .map { f ->
                val v = value(f, args[f.key]!!, names).replace('\n', ' ').take(80)
                when (f.type) { FieldType.SWITCH -> if (truthy(args[f.key]!!)) f.label.lowercase() else "not ${f.label.lowercase()}"; FieldType.NUMBER, FieldType.SLIDER -> "${f.label.lowercase()} $v${if (f.unit.isNotEmpty()) " ${f.unit}" else ""}"; else -> v }
            }.filter { it.isNotBlank() }.take(limit).joinToString(" · ")
    }

    private val DAY = listOf("Mon", "Tue", "Wed", "Thu", "Fri", "Sat", "Sun")
    fun days(raw: String): String {
        val s = raw.split(',').mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..7 }.toSortedSet()
        return when {
            s.isEmpty() || s.size == 7 -> "every day"
            s == sortedSetOf(1, 2, 3, 4, 5) -> "weekdays"
            s == sortedSetOf(6, 7) -> "weekends"
            else -> s.joinToString { DAY[it - 1] }
        }
    }

    fun trigger(node: TriggerNode, spec: (String) -> TriggerSpec?, names: (FieldType, String) -> String? = { _, _ -> null }): String = when (node) {
        is TriggerNode.Leaf -> {
            val s = spec(node.type)
            val a = s?.let { args(it.fields, node.args, names, 2) }.orEmpty()
            val base = (s?.title ?: "Unknown trigger") + if (a.isEmpty()) "" else " ($a)"
            (if (node.invert) "not $base" else base) + if (node.holdSec > 0) " for ${span(node.holdSec)}" else ""
        }
        is TriggerNode.Group -> {
            val parts = node.children.map { c -> trigger(c, spec, names).let { if (c is TriggerNode.Group && c.children.size > 1) "($it)" else it } }
            when (node.mode) { GroupMode.ALL -> parts.joinToString(" and "); GroupMode.ANY -> parts.joinToString(" or "); GroupMode.ONE -> "exactly one of " + parts.joinToString(", "); GroupMode.NONE -> "none of " + parts.joinToString(", ") }
        }
    }

    fun span(sec: Int): String = when { sec < 60 -> "$sec s"; sec % 3600 == 0 -> "${sec / 3600} h"; sec % 60 == 0 -> "${sec / 60} min"; else -> "${sec / 60} min ${sec % 60} s" }
}

/** Renames a variable everywhere it's used, without touching longer names that merely start the same. */
object Refactor {
    fun rename(text: String, from: String, to: String): String {
        val a = cleanName(from)
        return Regex("%" + Regex.escape(a) + "(?![A-Za-z_])").replace(text) { "%" + cleanName(to) }
    }

    fun renameVariable(ws: Workspace, from: String, to: String, actions: (String) -> ActionSpec?, triggers: (String) -> TriggerSpec?, inTask: String? = null): Workspace {
        val a = cleanName(from); val b = cleanName(to)
        fun t(s: String) = rename(s, a, b)
        fun args(m: Map<String, String>, fields: List<Field>) = m.mapValues { (k, v) -> if (fields.firstOrNull { it.key == k }?.type == FieldType.VARIABLE && cleanName(v) == a) b else t(v) }
        fun cond(c: Cond?): Cond? = when (c) { null -> null; is Cond.Test -> c.copy(left = t(c.left), right = t(c.right)); is Cond.Group -> c.copy(items = c.items.map { cond(it)!! }) }
        fun trig(n: TriggerNode): TriggerNode = when (n) { is TriggerNode.Leaf -> n.copy(args = args(n.args, triggers(n.type)?.fields.orEmpty())); is TriggerNode.Group -> n.copy(children = n.children.map(::trig)) }
        fun ui(n: UiNode): UiNode = n.copy(props = n.props.mapValues { (k, v) -> if (k == "var" && cleanName(v) == a) b else t(v) }, events = n.events.mapValues { (_, e) -> e.copy(command = t(e.command), setVar = if (cleanName(e.setVar) == a) b else e.setVar, setValue = t(e.setValue)) }, children = n.children.map(::ui))
        val global = isGlobalName(a)
        return ws.copy(
            tasks = ws.tasks.map { k -> if (!global && inTask != null && k.id != inTask) k else k.copy(params = k.params.map { p -> if (cleanName(p.name) == a) p.copy(name = b) else p }, steps = k.steps.map { s -> s.copy(args = args(s.args, actions(s.type)?.fields.orEmpty()), cond = cond(s.cond)) }) },
            flows = if (global) ws.flows.map { f -> f.copy(trigger = trig(f.trigger) as TriggerNode.Group) } else ws.flows,
            screens = if (global) ws.screens.map { s -> s.copy(root = ui(s.root)) } else ws.screens,
        )
    }
}
