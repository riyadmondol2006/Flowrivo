# New features, and why they're here

Chosen from public feature requests, reviews and competing apps, researched in December 2026. Votes are the supporter counts shown on Tasker's public request board at the time. Reddit and Google Play reviews couldn't be read directly, so nothing here rests on them.

| Feature | Why | Evidence |
|---|---|---|
| **Any of, all of, exactly one of, none of** for triggers, with nested groups | The most requested idea on the board, by a wide margin | [171 votes](https://tasker.helprace.com/i48-the-ability-to-use-or-in-the-context) |
| **Step-through testing** with pause flags and live variables, **dry run**, "try this step" | Complex tasks are hard to debug | [38 votes](https://tasker.helprace.com/i22-improved-debugging), [26](https://tasker.helprace.com/i115-enhanced-run-log) |
| **A trace of every run**: each step, its values, what it set, why it failed | "Tell you what exactly went wrong". Home Assistant's traces are the model | [Home Assistant](https://www.home-assistant.io/docs/automation/troubleshooting/) |
| **Replay** a run with the same inputs | Fixing a flow that depends on a message or a call | [n8n](https://docs.n8n.io/workflows/executions/debug/) |
| **Undo and redo**, and earlier versions of every flow and task | Mistakes should be cheap | [26 votes](https://tasker.helprace.com/i101-undo-button) |
| **Must last this long to count** on every state | Bluetooth dropping for half a second shouldn't set anything off | [27 votes](https://tasker.helprace.com/i174-grace-period-for-sensible-state-contexts-to-activate-deactivate) |
| **Recipes** with a short form, and a **plain sentence** for every flow | The learning curve is the most common complaint in the press | [Android Authority](https://www.androidauthority.com/p-3493686/) |
| **Health check**: what's missing, which flow needs it, what killed the app | Flows that stop without a word | Several forum threads |
| **"Lately"** on each flow: why it ran, or why it didn't | Same | Same |
| **Sharing without an account**, with a review before import | Requested for seven years | [54 votes](https://tasker.helprace.com/i265-allow-users-to-create-a-new-taskernet-account-instead-of-using-google-login) |
| **Daily backups** to any folder, readable JSON | Lost projects | [10 votes](https://tasker.helprace.com/i30-automate-xml-backup) |
| **Your own actions** with typed inputs, listed beside the built-in ones | Reuse without copy and paste | [12 votes](https://tasker.helprace.com/i1994-add-support-for-user-created-actions-and-contexts) |
| **If it fails**: stop, carry on, try again, or run another task | One clear choice per step | [n8n](https://docs.n8n.io/flow-logic/error-handling/) |
| **Rename a variable everywhere** | Safe refactoring | 41 votes |
| **Ask before running** | Builds trust in a new flow | [Apple Shortcuts](https://support.apple.com/guide/shortcuts/intro-to-personal-automation-apd690170742/ios) |
| **Put settings back afterwards** | Nobody should have to write the exit task by hand | |
| **Safe mode** after repeated crashes | A bad flow can't lock you out | |
| **MQTT, Home Assistant, BLE and iBeacon** built in | Smart homes without plugins | Several requests, 10 to 19 votes |
| **Your own AI provider and key**, with a draft you review first and change by talking | Choice of provider | [18 votes](https://tasker.helprace.com/i2004-add-option-use-openai-api-key) |
| **Fingerprint swipe trigger, and app lock** | Two separate requests | 71 and 33 votes |
| **Lists inside JSON** that every list step can change, not only add to and take from | One value no longer has to be taken apart into lists and put together again | |
| **One wake-up for every check** with the screen off, at the same round moment | Battery use is what people blame automation apps for | |
| **Don't tell me again** on the notification of a failed task | A task that may fail shouldn't cost you the warnings of all the others | |
| **A reference inside the app**, made from the same lists the app works with, one tap away in every form | A manual that's out of date is worse than none | |
| **Script functions for a computer's editor**: one file that completes and checks every function and action | Typing long scripts on a phone is no fun | |
| **Your own rows in a list**, laid out from ordinary elements | A list of plain words isn't enough for a good screen | |
| Sunrise and sunset, before my alarm, new photo, data used, phone picked up, internet really works | Small triggers people build by hand | |
