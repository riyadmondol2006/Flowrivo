package com.riyadm.flowrivo.core

/**
 * The script functions written down for a code editor on a computer, as a TypeScript declaration file. An editor such as VS Code then
 * completes and checks plain JavaScript. Made from [ScriptLibrary] and the actions themselves, so both always say the same.
 */
object ScriptTypes {
    const val FILE = "flowrivo.d.ts"
    private const val VAR = "Variable"

    /** The functions that aren't an action of their own: what to say about each, then its parameters and what it gives back. */
    private val BASICS = mapOf(
        "global" to ("The value of a variable every task shares, such as HomeMode or BATT" to "(name: string): string | undefined"), "local" to ("The value of a variable of this task" to "(name: string): string | undefined"),
        "setGlobal" to ("Changes a variable every task shares" to "(name: string, value: any): void"), "setLocal" to ("Changes a variable of this task" to "(name: string, value: any): void"),
        "flash" to ("A short message at the bottom of the screen" to "(text: any): boolean"), "performTask" to ("Runs another task. The last two arrive there as %par1 and %par2" to "(name: string, priority?: number | null, par1?: any, par2?: any): boolean"),
        "readFile" to ("The text in a file" to "(path: string): string | undefined"), "writeFile" to ("Writes text to a file, or adds it at the end" to "(path: string, text: any, append?: boolean): boolean"),
        "shell" to ("Runs a shell command and gives what it printed" to "(command: string, root?: boolean, seconds?: number): string | undefined"), "wait" to ("Waits this many milliseconds" to "(ms: number): void"),
        "profileActive" to ("Whether a flow is active right now" to "(name: string): boolean"), "taskRunning" to ("Whether a task is running right now" to "(name: string): boolean"),
        "convert" to ("Changes a value into another form" to "(value: any, type: Conversion): string | undefined"), "elemText" to ("Changes the text of an element on an open screen" to "(screen: string, element: string, position: 'repl' | 'start' | 'end', text: any): boolean"),
        "settings" to ("Opens a page of the phone's settings" to "(page?: string): boolean"), "stopTask" to ("Ends the task, as failed if you say so" to "(error?: boolean): void"), "exit" to ("Ends the script" to "(): void"),
    )

    fun write(actions: Collection<ActionSpec>): String {
        val by = actions.associateBy { it.id }
        return buildString {
            append("""
                // Every function a Flowrivo script can call, for the editor on your computer. The phone doesn't need this file.
                //
                // Put it in the same folder as your script, and start the script with these two lines:
                //   // @ts-check
                //   /// <reference path="$FILE" />
                //
                // Variables of your task are plain names in a script: %city is city, and the list %rooms is an array.
                // Name the ones you use, so the editor knows them too:
                //   /** @type {string} */ var city;
                //   /** @type {string[]} */ var rooms;
                //
                // Download it again after an update of Flowrivo.

                /** A variable, written the way tasks do. */
                type $VAR = `%${'$'}{string}`;
                type Conversion = ${ScriptLibrary.conversions.joinToString(" | ") { "'$it'" }};
                interface Result { /** Whether it worked. */ ok: boolean; /** Why it didn't. */ error: string; /** What it gave back, by name and without the %. */ vars: { [name: string]: string } }

            """.trimIndent())
            append("\n// Functions\n\n")
            BASICS.forEach { (n, b) -> append("/** ").append(b.first).append(". */\ndeclare function ").append(n).append(b.second).append(";\n") }
            ScriptLibrary.functions.forEach { f -> val s = by[f.action]; if (s != null) append(doc(s)).append('\n'); append("declare function ${f.name}(${params(f, s)}): ${if (f.gives.isEmpty()) "boolean" else "string | undefined"};\n") }
            ScriptLibrary.gone.forEach { (n, why) -> append(if (why.isEmpty()) "/** Not needed here, and does nothing. */\n" else "/** @deprecated ${clean(why)}. It gives false. */\n").append("declare function $n(...anything: any[]): boolean;\n") }
            append("\n// Everything else, through one function\n\ndeclare const fl: {\n")
            append("  /** Runs any action, with its fields by name. */\n  action<K extends keyof Actions>(id: K, fields?: Actions[K]): Result;\n  /** Runs one of your own tasks that is marked \"Use as an action\". */\n  action(id: `my.${'$'}{string}`, fields?: { [name: string]: any }): Result;\n")
            append("  get(name: string): string | null;\n  set(name: string, value: any): void;\n  flash(text: any): void;\n  /** Writes a line to the log of this run. */\n  log(text: any): void;\n  task(name: string, par1?: any, par2?: any): boolean;\n  read(path: string): string | null;\n  write(path: string, text: any, append?: boolean): boolean;\n  shell(command: string, root?: boolean, seconds?: number): string | null;\n  exit(): void;\n};\n")
            append("/** The same functions once more, for pages that call them this way. */\ndeclare const tk: typeof globalThis;\n\ninterface Actions {\n")
            actions.forEach { a -> append(doc(a, "  ")).append("\n  '${a.id}': {").append(a.fields.joinToString("") { f -> "\n    /** ${clean(f.label)}${if (f.hint.isBlank()) "" else ": ${clean(f.hint)}"} */ ${key(f.key)}${if (f.required) "" else "?"}: ${kind(f)};" }).append(if (a.fields.isEmpty()) "};\n" else "\n  };\n") }
            append("}\n")
        }
    }

    private fun clean(s: String) = s.replace("*/", "* /").replace(Regex("\\s+"), " ").trim().trimEnd('.')
    private fun key(k: String) = if (VAR_NAME.matches(k)) k else "'$k'"
    private fun doc(s: ActionSpec, pad: String = ""): String = pad + "/** " + listOfNotNull("${clean(s.title)}: ${clean(s.summary)}", s.note.ifBlank { null }?.let(::clean), s.needs.ifEmpty { null }?.let { n -> "Needs: ${n.joinToString { it.label }}" }, s.outputs.ifEmpty { null }?.let { o -> "Gives: ${o.joinToString { it.name }}" }).joinToString(". ") + ". */"
    private fun words(l: List<String>) = l.filter { it.isNotEmpty() }.joinToString(" | ") { "'${it.replace("\\", "\\\\").replace("'", "\\'")}'" }
    /** What a field takes. Everything ends up as text, so a variable fits anywhere. */
    private fun kind(f: Field): String = when (f.type) {
        FieldType.CHOICE -> f.choices.map { it.id }.let { c -> words(c) + (if ("" in c) " | ''" else "") + (if (c.any { it.toIntOrNull() != null }) " | number" else "") + " | $VAR" }
        FieldType.SWITCH -> "boolean | 'true' | 'false' | $VAR"
        else -> "string | number"
    }

    /** Works out from the expressions behind a function what each parameter is, and whether it can be left out. */
    private fun params(f: ScriptLibrary.Fn, s: ActionSpec?): String {
        val names = f.params.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val found = names.map { p ->
            val word = Regex("(?<![\\w.'])$p(?![\\w':])"); val (k, e) = f.args.entries.firstOrNull { word.containsMatchIn(it.value.replace(Regex("'[^']*'"), "''")) } ?: return@map "any" to false; val d = s?.field(k)
            val picks = Regex("\\(\\{([^}]*)\\}\\)\\[$p\\]").find(e)?.let { m -> Regex("(\\w+):").findAll(m.groupValues[1]).map { it.groupValues[1] }.toList() }
            val type = when {
                e == "__on($p)" -> "boolean | 'on' | 'off'"; "!!$p" in e || Regex("(?<!\\w)$p\\?'").containsMatchIn(e) -> "boolean"; "concat($p" in e -> "string | string[]"
                picks != null -> words(picks) + " | (string & {})"; e == p && d?.type == FieldType.CHOICE -> kind(d); d?.type == FieldType.NUMBER || d?.type == FieldType.SLIDER || Regex("$p(\\|\\||==)\\d").containsMatchIn(e) -> "number | string"
                // Numbers are fine wherever any text is, such as a size, a phone number or the volume.
                e == p && (d?.type == FieldType.TEXT || d?.type == FieldType.LONG_TEXT || d?.type == FieldType.CONTACT) -> "string | number"; else -> "string"
            }
            type to (e == "__on($p)" || e == p && d?.required == true)
        }
        // Whatever stands before a parameter that's needed has to be there as well, even if it may be empty.
        val last = found.indexOfLast { it.second }
        return names.withIndex().joinToString(", ") { (i, n) -> val (t, need) = found[i]; if (i > last) "$n?: $t" else if (need || t == "any") "$n: $t" else "$n: $t | null | undefined" }
    }
}
