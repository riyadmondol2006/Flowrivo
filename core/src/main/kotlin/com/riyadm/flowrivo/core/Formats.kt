package com.riyadm.flowrivo.core

import kotlinx.serialization.json.*

/** The saved data comes from a newer version of the app, so reading it would lose whatever that version added. */
class NewerFormat(val format: Int) : Exception("Saved by a newer version of Flowrivo")

/**
 * Brings saved flows from an older version up to date before they're read. Unknown names are skipped when reading, so a
 * renamed or moved setting has to be handled here or it would be lost without a word.
 *
 * To change the format: raise [Workspace.CURRENT_FORMAT], and add a step that turns the format before it into the new one.
 */
object Formats {
    /** Step n turns format n into format n + 1. */
    private val steps: Map<Int, (JsonObject) -> JsonObject> = emptyMap()

    /** Files from before the number was written down are the first format. */
    fun of(o: JsonObject): Int = (o["format"] as? JsonPrimitive)?.intOrNull ?: 1

    fun upgrade(o: JsonObject, to: Int = Workspace.CURRENT_FORMAT, by: Map<Int, (JsonObject) -> JsonObject> = steps): JsonObject {
        var at = of(o); if (at > to) throw NewerFormat(at)
        var x = o
        while (at < to) { x = (by[at] ?: error("Nothing turns format $at into ${at + 1}"))(x); at++; x = JsonObject(x + ("format" to JsonPrimitive(at))) }
        return x
    }
    /** Reads a workspace saved by this version or an older one. */
    fun workspace(text: String): Workspace {
        // Nearly always it's this version's own file, which needn't be taken apart twice.
        if (HERE.containsMatchIn(text.take(200))) return FlowrivoJson.decodeFromString(Workspace.serializer(), text)
        return FlowrivoJson.decodeFromJsonElement(Workspace.serializer(), upgrade(FlowrivoJson.parseToJsonElement(text).jsonObject))
    }
    private val HERE = Regex("^\\s*\\{\\s*\"format\"\\s*:\\s*${Workspace.CURRENT_FORMAT}\\s*[,}]")
}
