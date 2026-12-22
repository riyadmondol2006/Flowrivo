# Live checks

They drive a debug build through its browser API and look at what really happened on the device.

```bash
tools/build.sh :app:assembleDebug
tools/device.sh emulator-5582 setup 18735            # installs, permissions, browser access, prints the token file
T="18735 $HOME/.cache/flowrivo-build/token-emulator-5582 emulator-5582"
python3 tools/checks/flows.py $T                      # the engine
python3 tools/checks/doors.py $T web,share,gate       # everything outsiders could use
python3 tools/checks/elements.py $T                   # every screen element in every window style
python3 tools/device_test.py tools/cases.json ${T% *} # actions
```

Several checkouts can share a device. Put a whole session in a script and run it with `flock -w 3000 ~/.cache/flowrivo-build/<serial>.lock <script>`.
