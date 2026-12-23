# Live checks

They drive a debug build through its browser API and look at what really happened on the device.

```bash
tools/build.sh :app:assembleDebug
tools/device.sh emulator-5582 setup 18735            # installs, permissions, browser access, prints the token file
T="18735 $HOME/.cache/flowrivo-build/token-emulator-5582 emulator-5582"
python3 tools/checks/flows.py $T                      # the engine
python3 tools/checks/doors.py $T web,share,gate       # everything outsiders could use
python3 tools/checks/elements.py $T                   # every screen element in every window style
python3 tools/checks/seed.py $T                       # a few flows and tasks to look at, for the next three
python3 tools/checks/editors.py $T                    # lists, task editor, designer, flow editor and variables, used by hand
python3 tools/checks/ui.py $T phone,tiny,big,land     # every page at every size: names, target sizes, system bars
python3 tools/checks/state.py $T                      # edits survive a turn, a theme change and the app being killed
python3 tools/checks/panels.py $T                     # web pages, videos and typing in pages, dialogs and floating panels
python3 tools/checks/pages.py $T test,history,tiles,backup,look   # stepping through, versions, tiles, restore, themes. "first" needs an empty app
python3 tools/checks/many.py $T                       # 300 flows and tasks, last because it leaves them behind
python3 tools/device_test.py tools/cases.json ${T% *} # actions
```

Several checkouts can share a device. Put a whole session in a script and run it with `flock -w 3000 ~/.cache/flowrivo-build/<serial>.lock <script>`.

`ui.py` and `state.py` change the size, text scale, theme and rotation and put them back when they finish. If one is stopped halfway, run `ui.py` for one page to reset them.

On Android 8.1, dragging in `editors.py`, dark mode in `state.py` and the sizes called rtl, bold, buttons and dark use commands it doesn't have, so those lines can fail without anything being wrong. Look at the pictures of web pages, videos and floating panels there: that is where the versions differ most.
