# Live checks

They drive a debug build through its browser API and look at what really happened on the device.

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
python3 tools/device_test.py tools/cases.json ${T% *} # actions
```

Several checkouts can share a device. Put a whole session in a script and run it with `flock -w 3000 ~/.cache/flowrivo-build/<serial>.lock <script>`.

`triggers.py`, `engine.py`, `services.py`, `survive.py` and `builtins.py` place calls, send texts and use root, so they refuse to run on a real phone. Any emulator will do, whatever its port.
