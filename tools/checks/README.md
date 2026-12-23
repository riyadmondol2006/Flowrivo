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

## Every action

[cases-all.json](../cases-all.json) has at least one case for every action, grouped by category. It checks what really happened on the device, not only what the action says. A case that needs a certain Android version is skipped elsewhere, so the same file runs on any of our devices.

```bash
S=emulator-5582; tools/device.sh $S setup 18782
python3 tools/device_test.py tools/cases-all.json 18782 ~/.cache/flowrivo-build/token-$S $S                    # everything, 40 minutes or more
python3 tools/device_test.py tools/cases-all.json 18782 ~/.cache/flowrivo-build/token-$S $S "Files,play file and wait"   # some categories or cases
```

- The device has to be awake, unlocked and online. Airplane mode left on by somebody else fails the network cases.
- `fakes.py` stands in for web servers, MQTT, Home Assistant, AI services and Google Drive, on this computer only. It uses ports 18300 to 18302, so run one device at a time.
- "Through a shell" talks to the device's own adbd at port 5555. If nothing listens there, run `adb -s $S tcpip 5555` first.
- "Without permissions" takes every permission away and gives them back. If it's cut short, run `setup` again.
- No case sends a text, places a call or signs in to a real account. The top of `device_test.py` explains the format.
