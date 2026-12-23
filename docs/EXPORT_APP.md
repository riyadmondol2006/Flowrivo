# Export as app

Turns a project, task or screen into a signed APK on the phone. No computer, no server, and the result runs without Flowrivo.

## How it works

The installed base APK is the template, since it already holds the engine and every action. `Packager` copies it file by file in compressed form and rewrites four things:

| Part | What changes |
|---|---|
| `AndroidManifest.xml` | Package, version, name, provider addresses, task affinities, permissions, components. Class names stay under `com.riyadm.flowrivo` |
| `resources.arsc` | The word "Flowrivo" in texts, the running notification's text, the files behind the icon, the package name. Resource ids never change |
| `res/app_*` | Icon layers and the status bar icon, as compiled vectors or a PNG |
| `assets/app/` | `project.json` (a `Pack`) and `config.json` (an `ExportConfig`) |

Then it aligns (4 bytes for stored files, 16 KB for `.so`) and signs with schemes 2 and 3 through `apksig`.

| File in `export/` | Job |
|---|---|
| `StringPool`, `Axml`, `Arsc`, `Zip` | Read and write the file formats. No Android classes |
| `ManifestEdit`, `Packager`, `SigningKey` | Decide nothing, change what they're told. No Android classes |
| `ExportPlan` | Which permissions and components a project needs. A new permission or component belongs in its tables |
| `Exporter` | Phone side: gathers the project, draws the icon, keeps the key in the `Vault` |
| `Exported`, `ExportedApp` | What the exported app does when it starts |

Resource lookups through `R` use numbers, so the package name in `resources.arsc` could stay. It is changed anyway, because `getIdentifier` and `android.resource://` links read it. It is a fixed-size field, so nothing moves.

Share menu entries and spare quick settings tiles stay behind: `ManifestEdit` drops `android.app.shortcuts` when `ShareActivity` goes, and `Shortcuts` leaves only Settings behind the new app's icon.

A permission missing from `ExportPlan` is kept and listed on the export page as "Also included". `PlanTest` prints such names.

## Installing it

Android asks once to allow installs from Flowrivo. Play Protect may then recommend a scan, since it has never seen the app. That sends the app to Google, so it's the user's choice.

## Checking it

`tools/export_check.sh debug release` exports a sample from both APKs and checks them with `apksigner`, `aapt2` and `zipalign`. Results land in `~/.cache/flowrivo-build/export-<checkout>/`.

## Device check

`S` is the device's serial. Do this once on Android 8.1, where only signature scheme 2 counts, and once on a current version.

```bash
D=~/.cache/flowrivo-build/export-$(basename "$PWD"); P=my.flows.lights; A="adb -s $S"
# 1. The host-made sample installs, starts and updates in place
$A install -r $D/release-one.apk && $A shell monkey -p $P -c android.intent.category.LAUNCHER 1
tools/device.sh $S texts                     # Lights 💡 & more, Every evening, Panel, Hello
tools/device.sh $S tap Hello                 # flash: "Hello from the exported app"
$A install -r $D/release-two.apk && $A shell dumpsys package $P | grep -E 'versionCode|signatures'
$A logcat -d -b crash | tail -20             # nothing from my.flows.lights
$A shell run-as $P ls files/ 2>&1            # "not debuggable" is the right answer
# 2. Make one on the phone
tools/device.sh $S install && tools/device.sh $S start export/home
tools/device.sh $S tap "Make the app"        # scroll down first; about 10 s for a debug build
$A exec-out run-as com.riyadm.Flowrivo sh -c 'cat files/exports/*.apk' > $D/phone.apk
~/Android/Sdk/build-tools/37.0.0/apksigner verify --verbose --min-sdk-version 27 $D/phone.apk
$A install $D/phone.apk                      # or tap Install, then allow the source
```

`tools/checks/exported.py` does most of this by itself: own icon, copied values, a screen with a countdown as start page, what is left in the manifest and behind the icon, an update over a flow that was switched off.

Look at: the icon in the launcher, in themed icons and in the status bar; that turning a flow off survives step 1's update; that long-pressing the icon and App info both lead to its settings; that a task or screen chosen under "Tapping the icon" opens at once and turning the phone doesn't run it twice; that both apps run side by side; and saving the key, clearing Flowrivo's data, opening the key again and updating the exported app.
