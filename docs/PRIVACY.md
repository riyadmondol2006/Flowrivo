# Privacy

This is the text the app shows under **More, About, Privacy**, from `app/src/main/assets/privacy.txt`. Change both together.

Flowrivo has no account, no ads and no tracking. Nobody collects anything about you, and there is no server of ours that it talks to.

## What's kept on this phone

Your flows, tasks, screens, variables, earlier versions, backups and the activity log are in Flowrivo's private storage, where other apps can't read them. Passwords and keys are encrypted with a key that never leaves the phone. Uninstalling Flowrivo deletes all of it, except copies you saved elsewhere.

## What can leave the phone

- Whatever your own flows send: texts, web requests, mails, files. They do what you built, and nothing more.
- Android's backup, if you have it on. Google then keeps your flows, variables and settings with your account. The log, earlier versions, passwords and keys are left out. Turn it off in Android's settings if you don't want it.
- Backups to a folder you chose, and files you share.
- Once a day Flowrivo asks GitHub whether there's a newer version, and downloads it when you say so. GitHub then sees your internet address, and nothing about you or your flows. Turn it off under About.
- Map pictures come from OpenStreetMap, which sees your internet address and which part of the map you look at.
- AI steps send your prompt, and any picture you add, to the provider you picked, with your own key. Describe it sends what you type there, the drafts that came of it and a list of what Flowrivo can do. Google Cloud steps and Google Drive work the same way.
- Spoken words go to the speech app on your phone, and to Google if you choose its web mode or voices.

## What you can switch on

- Browser access lets a computer on your network see and change everything in Flowrivo, but only with the long address shown on the phone.
- Allow other apps lets apps on this phone see the names of your tasks and run them. Tasks in a locked project stay out of that list.
- Web request triggers answer on your network for as long as a flow uses them.
All three are off until you turn them on.

## The log

It holds what each step was given and what came out, with passwords and keys blanked. Clear it in Activity, or turn it off in Settings.

## Permissions

Flowrivo asks for one only when something you make needs it. Health check shows which flow uses what, and you can take a permission back in App info at any time.
