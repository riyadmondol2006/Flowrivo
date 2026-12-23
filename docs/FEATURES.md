# Everything besides actions, events and states

[PARITY.md](PARITY.md) compares actions, events and states, and is made by a program. This is the rest, compared by hand with Tasker 6.8.2 beta: how variables, tasks and profiles behave, what other apps can do, plugins, scripts, files, settings and tools.

**Same**: does the same job. **Better**: does it and goes further. **Limited**: works differently, with the reason. **Left out**: not there, with the reason. The last column says where to look, or which test proves it. Tests named `…Test` are unit tests, and names ending in `.py` are checks on a device in [tools/checks](../tools/checks/README.md).

## Variables and text

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Lowercase names belong to one task run, names with a capital are kept and shared | The same rule | Same | `Variables.kt` |
| Unset variables stay as written | The same | Same | `VariablesTest` |
| `%%name` reads or sets the variable another one names, nested as deep as you like | The same, up to 40 deep | Same | `VariablesTest` |
| `\%name` stops replacement, `\\%name` gives a backslash and the value | The same | Same | `LanguageTest` |
| Expand variables inside variables | Option in Set variable | Same | `var.set` |
| Lists: `(2)`, `(#)`, `(#>)`, `(#<)`, `(>)`, `(<)`, `()`, `(2:4)`, `(:3)`, `(3:)`, `(1,3,5)`, `(*)`, `(+x)`, `(+x+2:4)`, `(#?a/b)`, `($?a*)`, and `~R` for a regex | All of them. Also `(-1)` for the last item and sums as positions | Better | `LanguageTest` |
| Reading JSON by path, or by one name at any depth. First match alone, all of them with brackets | The same, with every list function behind it | Same | `LanguageTest` |
| `[=:=root=:=]` for JSON that is a list | The same | Same | `LanguageTest` |
| HTML and XML by CSS query, `=:=attribute`, `=:=html`, `{a=b}` and `«2»` inside | The same | Same | `LanguageTest` |
| CSV by column name | The same, and it finds out by itself whether commas, semicolons or tabs are used | Better | `LanguageTest` |
| Writing into JSON: Variable Set on `%data.name` or `%data.list(2).name`, adding to and taking from a list inside it, clearing a path | All of it. Sorting, joining, splitting, counting and converting work on a path too, and items nobody touches keep their kind, so "12" stays text | Better | `LanguageTest`, `gaps.py` |
| "Structured output" switch on each action | Always on. JSON without the name you ask for stays as written | Better | `Variables.kt` |
| `%err`, `%errmsg`. A step that works clears `%err` | The same. A step skipped by its condition leaves `%err` alone, where the original sets it to 1 | Better | `LanguageTest` |
| `%priority`, `%qtime`, `%caller()`, `%tasker_current_action_number`, `%par1`, `%par2` | The same names and the same wording in `%caller` | Same | `LanguageTest` |
| `%evtprm1`, `%evtprm2`… | Imported flows get them. New ones have readable names such as `%sms_from` | Better | `TriggerRegistry.kt` |
| Built-in global variables | All that still mean something. Import renames the few with another name | Limited: nine have no equivalent, see below | `BuiltIns.kt` |
| Maths: operators, brackets, 27 functions, constants, unset counts as 0 | All of them, plus comparisons, logic, `min`, `max`, `avg`, `clamp`, `if`, `rand` and more. `log` is the natural logarithm, as before | Better | `LanguageTest`, `MathsTest` |
| Date formats and offsets | The usual letters, twenty common formats recognised without one | Better | `date.format` |
| Search, sort and rename variables, hide built-ins | Search, change, delete, rename everywhere | Better | More, Variables |
| Variables of a project or profile, with a type, a title and a default, asked for on import | Inputs on a task, with a type, a title and a default. The ones marked for it are asked for on the import page | Same | `ImportBackupTest`, `ListsTest` |

Built-in variables without an equivalent: `%CPUFREQ` and `%CPUGOV` (read them with Shell command), `%DEVTID` and `%SIMNUM` (Android no longer lets apps read them), `%PNUM` (phones rarely know their number), `%ECC`, `%MMSRS`, `%TETHER`, `%WIMAX`.

## Conditions and patterns

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| 14 operators, among them matches, regex, less, more, even, odd and is set | All, plus at most, at least and contains | Better | `Model.kt` |
| Patterns: `*`, `+`, `/`, a leading `!`, a capital makes case count | The same | Same | `MatchingTest` |
| `~R` and `!~R` in front of any pattern | The same | Same | `LanguageTest` |
| `C:ANY`, `C:FAV` and `CG:group` for callers, with `/` and `!` | The same | Same | `People` in `Device.kt` |
| Joining with And, Or, Xor and their stronger versions | Groups: all of, any of, exactly one of, none of. Import works out the same groups | Better | `Joins` in `TaskerImport.kt` |
| Dates and times in comparisons | `2026-12-01` compares as a date | Better | `LanguageTest` |

## Tasks

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| If, Else If, For, Goto by number or label, Stop, Return, labels, switched-off actions | All. Add Leave loop and Next item | Better | `RunnerTest` |
| For works out its items again on every round | They're worked out once, so changing the list inside the loop is safe | Better | `Runner.kt` |
| Jumping into the middle of an If can run two branches | It never does | Better | `RunnerTest` |
| Same task twice: ignore the new one, stop the old one, or run both | Those three, and wait in line | Better | `RunnerTest` |
| Priorities from 0 to 50 decide whose action goes next | When several flows react to the same thing, the one with the higher priority starts first. After that their tasks run side by side, and `%priority` tells the number | Limited: no action waits for another task's action | `engine.py` |
| Keep the device awake during a task | The same | Same | `Hub.kt` |
| Continue task after error | Per step: stop, carry on, try again, or run another task | Better | `RunnerTest` |
| Task without a name | Every task has a name. Import takes it from the profile | Limited: easier to find again | `TaskerImport.kt` |
| Task icon and comments | The same | Same | Task settings |
| Show a task in the notification while it runs | Show while it runs, per task: a quiet notification of its own with a stop button. One that's done within a second never shows. Imported tasks keep the original's choice, which is on unless switched off | Same | `gaps.py` |
| Task variables passed on and back in Perform Task, chosen by pattern | The same | Same | `flow.run_task` |
| Up to how many tasks at once | No limit for different tasks, 100 waiting for one task | Better | `Runner.kt` |
| Running an action on its own | Try this step, and Pick and run any action | Same | Task editor, `fl.quick` |

## Flows, called profiles in the original

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Up to three states, one event, a time, a day, a place and an app, all of which must hold | As many triggers as you like, in groups | Better | `Engine.kt` |
| Enter and exit task. With an event, both run one after the other | The same. Import joins the two for events | Same | `ImportParityTest` |
| Cooldown, limited repeats | Rest between runs, Stop after this many runs | Same | Flow options |
| Delete when the repeats have run out | The flow is switched off, not deleted | Limited: nothing disappears without you | `ImportBackupTest` |
| Restore settings when it ends | Put settings back afterwards: volumes, sound mode, Do Not Disturb, brightness, timeout, rotation, touch sounds and vibration, notification light, auto-sync, car mode. With a shell also Wi-Fi, Bluetooth, mobile data, airplane mode, dark theme, Battery Saver, location, NFC and screen saver; Battery Saver, location and screen saver need only secure settings access | Better. Limited without a shell: Android keeps Wi-Fi, Bluetooth and the dark theme to itself, so import tells you to add them to the exit task. The hotspot, USB tethering and wallpaper never go back by themselves: a shell can only start a hotspot under a new name and password, tethering shares its setting with whatever else the cable does, and the wallpaper would need a copy of the picture | `Switches`, `gaps.py` |
| Enforce task order | Run its tasks in order | Same | `TurnsTest`, `language.py order` |
| Run the exit task at start-up if it isn't active | Tidy up when Flowrivo starts | Same | `language.py order` |
| Show in the notification while active | The notification names active flows, for all of them or none | Limited: one switch in Settings | `Notices.kt` |
| Comments, priority | Note. Priority as for tasks | Same | Flow options |
| Named contexts shared by several profiles | Duplicate a flow, or let one flow set a variable that others check | Left out: a change in one place that quietly changes others surprised people | |
| Times from variables, as `9.30`, `09:30` or seconds since 1970 | The same | Same | `clock` in `BasicTriggers.kt` |
| Application context for services | App open looks at what's on screen | Left out: Android no longer lets apps see other apps' services | |
| How to find the place: GPS, network or both | Whatever works best, GPS or networks nearby, for the place trigger and for Get location. When the one you chose is switched off, it says so | Same | `Places`, `gaps.py` |

## Screens, called scenes in the original

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| 17 elements, placed by hand at fixed spots | 33 elements that lay themselves out, and a free canvas for fixed spots | Better | `Elements` in `Render.kt` |
| Overlay, blocking overlay, dialog, full screen | Those, plus bottom sheet, widget and screen saver | Better | `ScreenHost.kt` |
| Tasks from a tap, a long tap, a change, a stroke, an item | The same, and swipes instead of strokes | Same | `elements.py` |
| Tasks from focus, a tapped link or a key press | The same, each with a filter. Links in plain HTML text report too, and focus and leaving are two events. 18 events in all | Better | `screens2.py events`, `ImportScenesTest` |
| Variables shared between the scene and its tasks | A switch in Show screen, on for imported scenes: the task that opened it, the screen and the tasks it starts all work on the same ones. Off, a screen has its own and its tasks get a copy | Same | `screens2.py share`, `SharedVarsTest` |
| `%scene_name`, `%element_name`, `%new_val`, `%old_val`, `%tap_label`, `%tap_index`, `%key_name` | `%screen`, `%element`, `%value`, `%old_value`, `%index`. Import renames them | Same | `ImportBackupTest` |
| HTML in a web element that calls Tasker's functions | Switch on "Let my HTML run actions" | Same | `language.py web` |
| The same functions on a website, with `tk.` in front | A site can only send a command, and only if you allow it | Limited on purpose: a website could change overnight | `ScreenBridge` |
| Item layouts, action bar, tabs per scene | A list holds the elements each row is made of, in one column or several. Title bar with buttons and a menu, tabs. Rows can stay selected. Import builds all of it, with the action behind each row and button | Limited: a drop-down takes over icons, text size and colour, and import says so when there was more | `ImportScenesTest`, `screens2.py rows` |
| Different layout in landscape | Screens adapt by themselves | Better | `Render.kt` |
| Scene editor of 6.6 and later, stored as code | | Left out: import says so and keeps the name | `TaskerScenes.kt` |

## Ways to start a task

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Task widget, shortcut | My tasks widget, your own widgets, home screen shortcuts | Better | `Widgets.kt`, `wid.pin` |
| Shortcuts that launchers, gesture and button apps can choose from | The same, listed as "Flowrivo task" | Same | `language.py outside` |
| Timer widget | Set timer: a countdown in a notification, on a widget or on a screen, which survives a restart and runs a task | Better | `extras.py countdown` |
| Three task buttons in the notification | Settings, Quick access | Same | `QuickAccess.kt` |
| Four tasks behind the app icon | Settings, Quick access | Same | `QuickAccess.kt` |
| Quick settings tiles, 50 | 50, with tap, long press and double tap | Same | `services.py tiles` |
| Android's device controls, the power menu | Switches, sliders and buttons | Same | `DeviceControls` |
| Second launcher icon | The same | Same | Settings |
| Being the camera, notes, car or voice app to catch a hardware button | | Left out: Flowrivo can be the assistant, and Button pressed catches keys | |
| Share menu, with one entry per task | One entry for Flowrivo, and one for each flow that waits for something shared. Before Android 10 only the first | Same | `extras.py share` |
| Selected text menu | The same trigger | Better | `ShareActivity` |
| Google Assistant phrases | | Left out: needs an app published on Google Play and approved by Google | |
| NFC tags | Tags you write, any tag that no other app opens, and tags with a web address or text. For those Android asks which app should have them, and offers Flowrivo only while a flow waits for a tag | Limited: from Android 16, web addresses go straight to the browser, and a tag that names an installed app always starts that app | `TagDoor`, `gaps.py` |

## Other apps, and a computer

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Other apps run a task through an intent, after a permission | Allow other apps in Settings, then an intent. The sender gets the result back | Better | `ExternalReceiver`, `language.py outside` |
| Send commands, `command=:=a=:=b` | The same, from other apps, tiles, web pages and device controls | Same | `fl.command` |
| Content provider that lists tasks | `content://com.riyadm.Flowrivo.tasks/tasks` and `/prefs`, with the columns the original documents. Names only, only while Allow other apps is on, and nothing from locked projects | Limited: the address is our own. Two apps can't have the same one, and claiming the original's would stop Android from installing both | `TaskNames`, `gaps.py` |
| Run a task from a computer over ADB | One line, and the answer is printed | Better | See below |
| Web server through the HTTP Request event | The same, with a token and rate limits | Better | `net.http` |
| Tools for AI assistants over MCP while the app is open | Tasks marked "Use as an action", without the app on screen | Better | `WebUi.kt` |
| Build tasks from a computer | A page in the browser that edits and runs tasks | Better | Browser and AI access |
| Remote access through Firebase and other phones | Web requests, MQTT or Home Assistant | Limited: no server of ours in between | |

From a computer, with Allow other apps switched on:

```
adb shell am broadcast -n com.riyadm.Flowrivo/com.riyadm.flowrivo.system.ExternalReceiver \
  -a com.riyadm.flowrivo.RUN_TASK --es task "Lights off" --es par1 kitchen
```

`result=1` comes with the returned value, `result=2` with the reason it failed, `result=3` means the task takes longer than eight seconds and carries on.

## Plugins

Checked with a small plugin inside debug builds: `language.py plugin,events`.

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Actions, states and events of Locale plugins | The same | Same | `Plugins.kt` |
| Telling plugins what the host can do | The same number, so plugins offer everything | Same | `Plugins.introduce` |
| Variables only in the settings a plugin lists, or written as JSON | The same. A plugin that lists none gets them everywhere | Better | `Plugins.decode` |
| Variables back from a plugin, lists too | The same | Same | `Plugins.fire` |
| Plugins that finish later, with a time limit of their own | The same. The longer of the two limits counts | Same | `Plugins.fire` |
| The plugin's own error message in `%errmsg`, its number in `%err` | The same | Same | `Plugins.fire` |
| Details that come with an event | The same | Same | `Plugins.watchEvent` |
| Settings inside settings | Kept when you set a plugin up here. The original wrote them out as plain text, so its files don't contain them | Better | `Plugins.encode` |

## Scripts

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| JavaScript with variables as plain names, both ways. New `var` names come back too | The same, with `let` and `const` as well. Lists arrive as arrays | Better | `ScriptTest`, `language.py js` |
| About 110 functions, from `alarmVol` to `zip` | All of them, each running one of our actions. `fl.action(id, fields)` runs any other | Better | `ScriptLibrary.kt` |
| `callBlock`, `callDivert`, `callRevert`, `setAirplaneRadios` | They return false and say why in the log | Left out: Android took these away | `ScriptLibrary.kt` |
| `alert`, `confirm`, `prompt` | The same, in our own dialogs | Same | `language.py js` |
| Libraries from a file or an address, auto exit, timeout | The same | Same | `Scripts.kt` |
| Java Function, with objects kept between steps | Java code: whole snippets in one step, and `tasker.setJavaVariable` keeps objects for the next one | Limited: import switches old steps off and shows the line of Java | `code.java` |
| Java code with a helper object: variables, tasks, commands, logs, toasts, shell, JSON, a temporary activity | The same object with the same names | Same | `JavaTools.kt`, `language.py java` |
| Its RxJava streams, class proxies, icons and image buffer | | Left out: use a trigger or an image step | |
| Shell as the app, through Shizuku, ADB or root | The same, and it picks the best route | Better | `code.shell` |
| JavaScript template for working on a computer | A file to download in the browser editor, with every function and every action declared. An editor such as VS Code completes and checks scripts with it | Better | `ScriptTypes.kt`, `screens2.py script` |

## Files, sharing and backups

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Export a project, profile, task or scene as XML | As readable JSON | Same | Share |
| Import `.prj`, `.prf`, `.tsk`, `.scn` and full backups | All of them | Same | `ImportParityTest`, `ImportBackupTest` |
| A share as one long link, `taskertask://…` | Opens the import page | Same | `language.py outside` |
| TaskerNet links | | Left out: its service is Tasker's own. Import it there and export the file | `Backups.kt` |
| A task that runs right after importing | | Left out: nothing imported runs until you've looked at it | |
| Description as text, for forums | Copy as text, on flows and tasks. Share these steps, on every run | Better | `extras.py text` |
| Daily backup, backup to Google Drive | Daily, to any folder. A cloud app's folder works | Better | Backups |
| Passwords and keys in a backup, encrypted | Never in a backup | Better | `Vault.kt` |
| Undo | Undo and redo, and forty earlier versions of everything | Better | `StorageTest` |

## Export as app

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| A project or task as an app of its own, through App Factory, a second app | Built in, no other app needed | Better | [EXPORT_APP.md](EXPORT_APP.md) |
| Name, package, version, icon, start task | The same, and a screen can be the start page | Better | Export as app |
| Choosing permissions, features and plugins by hand | Worked out from the steps, and you can change them | Better | `ExportPlan.kt` |
| Own signing key, export and import | The same | Same | `SigningKey.kt` |
| Minimum and target Android version, debug builds | Same as Flowrivo's own | Left out: anything else would stop steps from working | |
| `%launch_data` | What a shortcut or link handed over: the data an exported app or a shortcut was opened with, the text you gave a home screen shortcut, or the link on an NFC tag that runs a task. `%caller1` says what started it | Same | `gaps.py` |

## Settings

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Theme, colours | Auto, light, dark, black, wallpaper colours | Better | Settings |
| Text sizes, screen orientation, status bar, animations, tips | Follows Android's own settings | Better | |
| Lock code, also per project | Fingerprint or the phone's PIN, for the whole app or for single projects. A backup or the browser editor still shows everything | Same | `extras.py lock` |
| How to notice the open app, and how often | Three ways, or whatever works best | Same | Settings |
| How often to check location, Wi-Fi and mobile towers | The same | Same | Settings |
| Separate limits with the screen off, and per sensor | With the screen off, places, Wi-Fi, Bluetooth and towers are checked every 5 minutes, all at the same moment, or as often as you set. The original waits 10 | Same. Sensors have no setting of their own: Android decides which of them keep going while the phone sleeps | `Pace`, `gaps.py` |
| Alarm clock method for reliable times | Extra reliable alarms | Same | Settings |
| Gesture calibration and radius | Shake strength and gestures are set in the trigger | Better | `sensor.gesture` |
| Encryption method and rounds | One strong method, AES-256 | Better | `CryptoActions` |
| Files encrypted by the original, `.tec` | | Left out: decrypt them there first | |
| Which action errors to show | Tell me when a task fails, for all of them, and Don't tell me when it fails for one, in its settings or on the notification itself. What happens on an error is set per step, and a step that carries on after one is imported that way | Same | `gaps.py` |
| Beginner mode | | Left out: options you rarely need are tucked away instead | |

## Finding, arranging and testing

| In the original | In Flowrivo | Status | Where |
|---|---|---|---|
| Projects as tabs, with an icon | The same | Same | Home |
| Projects switched on or off, with a comment | Turn flow on or off works on a whole project. Comments are kept from an import | Same | `fl.flow` |
| Sorting by name or age | By name, by age, by last run, or your own order by dragging | Better | `extras.py newest` |
| Several at once: copy, move, delete, switch off | Flows, tasks, screens and steps. Steps also go from one task to another | Same | Lists and task editor, `editors.py` |
| Search in everything | The same | Same | Search everything |
| Play, step, stop | Step through with values, stop flags, dry run, try one step | Better | Ways to test |
| Run log | Every run with each step, its values and what it changed, and Replay | Better | Activity |
| Permission check | Health check: what's missing, and which flow needs it | Better | Health check |
| Help for every action | Reference: every action, trigger and element with its fields, what it needs and what it gives. Made from the app's own lists, so it's never out of date. A help button in each form opens the right entry | Better | More, Reference. `ReferenceTest` |
| Ready-made examples | Recipes with a form | Better | Recipes |
| AI that builds things in a chat | A draft from one sentence, with your own key. Say what to change and it makes a new one, as often as you like. Nothing is saved until you accept it | Limited: it makes one new flow with its tasks, and doesn't touch what you already have | Describe it. `DraftTest`, `screens2.py talk` |
| 21 languages | English | Left out for version 1.0 | |
