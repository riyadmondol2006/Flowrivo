# Live checks

They drive a debug build through its browser API and look at what really happened on the device.

```bash
tools/build.sh :app:assembleDebug
tools/device.sh emulator-5582 setup 18735            # installs, permissions, browser access, prints the token file
T="18735 $HOME/.cache/flowrivo-build/token-emulator-5582 emulator-5582"
python3 tools/checks/flows.py $T                      # the engine
python3 tools/checks/doors.py $T web,share,gate       # everything outsiders could use
python3 tools/checks/elements.py $T                   # every screen element in every window style
python3 tools/checks/language.py $T                   # scripts, plugins, task order, callers from outside
python3 tools/checks/promises.py $T                   # what docs/NEW_FEATURES.md promises
python3 tools/checks/exported.py $T                   # Export as app, with an update over it
python3 tools/checks/key.py $T                        # the signing key: save, replace, open again
python3 tools/checks/profile.py $T                    # beside a copy in a work profile
python3 tools/checks/big.py $T                        # a very large project
python3 tools/device_test.py tools/cases.json ${T% *} # actions
```

Several checkouts can share a device. Put a whole session in a script and run it with `flock -w 3000 ~/.cache/flowrivo-build/<serial>.lock <script>`.
