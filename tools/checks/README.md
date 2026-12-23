# Live checks

They drive a debug build through its browser API and look at what really happened on the device.

Any emulator will do whose name starts with `flowrivo`. These two were used, Android 15 and the oldest supported version, 8.1:

```bash
echo no | avdmanager create avd -n flowrivo35 -d pixel_6 -k "system-images;android-35;google_apis;x86_64"
echo no | avdmanager create avd -n flowrivo27 -d "Nexus 5" -k "system-images;android-27;default;x86_64"
emulator -avd flowrivo35 -port 5582 -no-window -no-audio -no-snapshot
```

```bash
tools/build.sh :app:assembleDebug
tools/device.sh emulator-5582 setup 18735            # installs, permissions, browser access, prints the token file
T="18735 $HOME/.cache/flowrivo-build/token-emulator-5582 emulator-5582"
python3 tools/checks/flows.py $T                      # the engine
tools/checks/helper/build.sh                          # a small second app for the next two: notifications, media, buttons, a plugin
python3 tools/checks/triggers.py $T                   # every trigger, caused from outside. Names: groups or trigger ids
python3 tools/checks/services.py $T                   # tiles, widgets, keyboard, screen saver, plugins, other apps
python3 tools/checks/engine.py $T                     # nested groups, priorities, limits, putting settings back, Doze, 100 flows
python3 tools/checks/survive.py $T kill,update,crash  # and off, clock, boot. boot restarts the phone twice
python3 tools/checks/builtins.py $T                   # every built-in variable against what adb says
python3 tools/checks/doors.py $T web,share,gate       # everything outsiders could use
python3 tools/checks/elements.py $T                   # every screen element in every window style
python3 tools/checks/language.py $T                   # scripts, plugins, task order, callers from outside
python3 tools/checks/promises.py $T                   # what docs/NEW_FEATURES.md promises
python3 tools/checks/extras.py $T                     # share menu entries, locked projects, countdowns, flows as text, sorting by age, asked on import
python3 tools/checks/gaps.py $T                       # lists inside JSON, switches put back, GPS or network, running tasks, quiet failures, screen off, tags, %launch_data, task names
python3 tools/checks/screens2.py $T                   # the reference, changing a draft by talking, focus, links and keys on screens, row layouts, shared variables, the file for script editors
python3 tools/checks/update.py $T newer.apk           # looks for a new version, downloads and installs it. newer.apk: VERSION_CODE=900 tools/build.sh :app:assembleDebug
python3 tools/checks/pictures.py $T                   # takes the pictures in docs/images, with made-up flows
python3 tools/checks/exported.py $T                   # Export as app, with an update over it
python3 tools/checks/key.py $T                        # the signing key: save, replace, open again
python3 tools/checks/profile.py $T                    # beside a copy in a work profile
python3 tools/checks/big.py $T                        # a very large project
python3 tools/checks/seed.py $T                       # a few flows and tasks to look at, for the ones below
python3 tools/checks/editors.py $T                    # lists, task editor, designer, flow editor and variables, used by hand
python3 tools/checks/ui.py $T phone,tiny,big,land     # every page at every size: names, target sizes, system bars. Pages that start with + take a few taps, "+" alone does only those
python3 tools/checks/state.py $T                      # edits survive a turn, a theme change and the app being killed
python3 tools/checks/panels.py $T                     # web pages, videos and typing in pages, dialogs and floating panels
python3 tools/checks/pages.py $T test,history,tiles,backup,look   # stepping through, versions, tiles, restore, themes. "first" needs an empty app
python3 tools/checks/hands.py $T                      # pickers, conditions, import, share, search, Health check, recipes, one action, folding, settings
python3 tools/checks/order.py $T                      # the order a screen reader meets things in
python3 tools/checks/colours.py $T                    # contrast of every text, measured, with four wallpaper colours. Android 12 and later, needs Pillow
python3 tools/checks/many.py $T                       # 300 flows and tasks, last because it leaves them behind
python3 tools/device_test.py tools/cases.json ${T% *} # actions
```

Several checkouts can share a device. Put a whole session in a script and run it with `flock -w 3000 ~/.cache/flowrivo-build/<serial>.lock <script>`.

`triggers.py`, `engine.py`, `services.py`, `survive.py`, `gaps.py` and `builtins.py` place calls, send texts and use root, so they refuse to run on a real phone. Any emulator will do, whatever its port.

`setup` can give up when a slow emulator takes too long to open the app the first time. Run it again.

On Android 8.1, look at these by hand, since the checks only see that nothing broke:

- Only signature scheme 2 counts there, so `exported.py` and `key.py` matter most
- `key.py` saves the key in the form 8.1 can open. A key made by a newer keytool may be refused, with an explanation
- Its web view is old. `language.py js,web` shows whether scripts still run in it
- `profile.py` stops at once when the system image has no work profiles

## Every action

[cases-all.json](../cases-all.json) has at least one case for every action, grouped by category. It checks what really happened on the device, not only what the action says. A case that needs a certain Android version is skipped elsewhere, so the same file runs on any of our devices.

```bash
S=emulator-5582; tools/device.sh $S setup 18782
python3 tools/device_test.py tools/cases-all.json 18782 ~/.cache/flowrivo-build/token-$S $S                    # everything, 40 minutes or more
python3 tools/device_test.py tools/cases-all.json 18782 ~/.cache/flowrivo-build/token-$S $S "Files,play file and wait"   # some categories or cases
```

- The device has to be awake, unlocked and online. Airplane mode left on by somebody else fails the network cases.
- `fakes.py` stands in for web servers, MQTT, Home Assistant, AI services and Google Drive, on this computer only. It uses ports 18300 to 18302. `FAKES=18310` moves them, so two devices can run at the same time.
- "Through a shell" talks to the device's own adbd at port 5555. If nothing listens there, run `adb -s $S tcpip 5555` first.
  The Android 8.1 emulator never listens there itself. `adb -s emulator-5594 reverse tcp:5555 tcp:5595` leads its port back to it through this computer.
- Run nothing beside checks that touch the screen. Everything that reads the screen with `uiautomator` switches accessibility services off for that moment, and the steps of another check then fail with "Turn on Flowrivo's accessibility service".
- Up to Android 9, a window from an app in the background comes five seconds late after Home was pressed.
- Start `seed.py`, `editors.py`, `hands.py`, `state.py` and `extras.py lock` on a fresh `setup`. They look for things in lists, and `triggers.py` leaves 160 flows behind.
- After several kills in a row Android waits longer each time before it restarts an app, up to many minutes. Run `survive.py kill` first or after `survive.py boot`, or "back after a kill" fails with nothing wrong.
- "Without permissions" takes every permission away and gives them back. If it's cut short, run `setup` again.
- No case sends a text, places a call or signs in to a real account. The top of `device_test.py` explains the format.

`ui.py` and `state.py` change the size, text scale, theme and rotation and put them back when they finish. If one is stopped halfway, run `ui.py` for one page to reset them.

On Android 8.1, dragging in `editors.py`, dark mode in `state.py` and the sizes called rtl, bold, buttons and dark use commands it doesn't have, so those lines can fail without anything being wrong. Look at the pictures of web pages, videos and floating panels there: that is where the versions differ most.

`browser/editor.js` tests the browser editor in a real browser. It's a Playwright function: put in the token and a folder for pictures where it says so.
