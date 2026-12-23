# How Flowrivo is put together

Kotlin throughout, Jetpack Compose for UI. Two modules:

- `core`: plain Kotlin, no Android. Model, variables, maths, conditions, the task runner, core actions, the Tasker importer. Fast unit tests live here.
- `app`: everything that touches Android.

## Words

A **flow** (`FlowDef`) is a tree of **triggers** plus an enter task and an optional exit task. A **task** (`TaskDef`) is a list of **steps**. A **screen** (`ScreenDef`) is a tree of elements shown as a page, dialog, sheet, floating panel, widget or screen saver. All of it lives in one `Workspace`, saved as readable JSON.

## Where things are

| Path | What |
|---|---|
| `core/.../Runner.kt` | Runs steps, control flow, retries, traces, debugger, dry run |
| `core/.../Spec.kt` | `ActionSpec`, `TriggerSpec`, `Field` and the form DSL |
| `core/.../TaskerImport.kt` | Reads Tasker XML. `Field.legacy` is the argument position, choice order matters |
| `core/.../TaskerCodes.kt` | Translates one Tasker code at a time where positions alone aren't enough: results, built-in names, steps to switch off |
| `core/.../TaskerScenes.kt` | Turns old scenes into screens, argument by argument |
| `core/.../Variables.kt`, `Lists.kt` | `%name`, `%list(2:4)`, `%json.path()`, and writing into JSON |
| `core/.../ScriptLibrary.kt` | The functions scripts can call by name, each mapped to an action |
| `core/.../ScriptTypes.kt` | The same functions and every action, declared for a code editor on a computer |
| `core/.../Draft.kt` | What goes to an AI provider for "Describe it", and a careful reading of the answer |
| `core/.../Formats.kt` | Brings saved data from an older version up to date. Read it before changing `Model.kt` |
| `core/.../Turns.kt` | Keeps a flow's enter and exit tasks in order |
| `core/.../Watching.kt` | Decides when a flow turns on or off, apart from Android so it can be tested |
| `app/.../Hub.kt` | Owns every long-lived object, one per process |
| `app/.../engine/Engine.kt` | Watches enabled flows, evaluates trigger trees, starts tasks |
| `app/.../engine/Switches.kt` | Wi-Fi, Bluetooth and the other switches a flow puts back, each with how to read it and how to change it |
| `app/.../engine/Pace.kt` | When to look around again, with the screen on and off |
| `app/.../engine/*Triggers*.kt` | Each trigger is a spec plus a `Flow<Signal>` |
| `app/.../actions/*.kt` | Each action is a spec plus a suspend function on `StepScope` |
| `app/.../system/` | Android services, permissions (`Needs`), notifications, backups, plugins (`Plugins`), what other apps may do (`Outside`, `TaskNames`), when Android offers us a tag (`TagDoor`) |
| `app/.../net/` | Small HTTP server, MQTT client, browser API, MCP, OAuth |
| `app/.../screens/` | Element catalogue, renderer, overlays |
| `app/.../export/` | Turns a project into its own signed APK, see [EXPORT_APP.md](EXPORT_APP.md) |
| `app/.../ui/` | Theme, shared parts, pages. `Reference.kt` is the help, made from the registries |

## Adding an action

Add an `action(id, title, summary, taskerCodes…, needs, form = { … }) { … }` in the right file. Read fields with `str`, `int`, `bool`, `choice`; write results with `set` and `setList`; stop with `fail("what went wrong and what to do", Need.X)`. Never pretend something worked: check the result where Android can refuse silently. Wait with `TaskLookup.sleep`, since a plain `delay` stops counting while the phone sleeps.

## Changing the saved format

Adding a field with a default is safe: older files read as before. Renaming, moving or removing one isn't, because unknown names are skipped without a word. Then raise `Workspace.CURRENT_FORMAT` and add a step to `Formats`. A test fails if a step is missing. A file from a newer version is left untouched, and the app says so.

## House rules

- Words on screen are plain and short. Sentence case, no em dashes, no exclamation marks. Errors say what happened and how to fix it.
- Colour has meaning: orange is When, green is Do, indigo is After. Use `LocalFlow` and the Material roles, never raw colours.
- Kotlin quirk: `fun f() = x; next()` on one line doesn't parse. Put a line break after an expression-bodied local function.
- Flowrivo is written from scratch. The original app is a reference for which features exist, never a source of code, text or artwork.

## Building and testing

`tools/build.sh :core:test :app:testDebugUnitTest :app:assembleDebug` builds and tests. It queues behind other checkouts. `tools/device.sh` and `tools/device_test.py` drive a device, and [tools/checks](../tools/checks/README.md) holds longer live checks. `tools/parity.sh` rebuilds [PARITY.md](PARITY.md) after an action, trigger or built-in changes; a test fails until you do.
