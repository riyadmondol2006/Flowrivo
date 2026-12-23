<p align="center">
  <img src="docs/images/logo.svg" width="120" height="120" alt="Flowrivo app logo: a white F drawn as a flowing line on green">
</p>

<h1 align="center">Flowrivo</h1>

<p align="center">
  <b>Free, open source automation app for Android, and a modern Tasker alternative.</b><br>
  When something happens, do this, and put it back after. No ads, no account, no root needed.
</p>

<p align="center">
  <a href="https://github.com/riyadmondol2006/Flowrivo/releases/latest"><img src="https://img.shields.io/github/v/release/riyadmondol2006/Flowrivo?label=download&amp;color=00796B" alt="Latest release"></a>
  <a href="https://github.com/riyadmondol2006/Flowrivo/releases"><img src="https://img.shields.io/github/downloads/riyadmondol2006/Flowrivo/total?color=00796B" alt="Downloads"></a>
  <img src="https://img.shields.io/badge/Android-8.1%2B-00796B" alt="Android 8.1 or later">
  <a href="LICENSE"><img src="https://img.shields.io/badge/license-Apache--2.0-00796B" alt="Apache License 2.0"></a>
  <a href="https://github.com/riyadmondol2006/Flowrivo/actions/workflows/release.yml"><img src="https://github.com/riyadmondol2006/Flowrivo/actions/workflows/release.yml/badge.svg" alt="Build status"></a>
</p>

<p align="center">
  <a href="https://github.com/riyadmondol2006/Flowrivo/releases/latest/download/Flowrivo.apk"><b>Download Flowrivo.apk</b></a>
</p>

Flowrivo automates your Android phone. Pick **when** something should happen, **what to do**, and what to put back **after**: turn on Do Not Disturb at night, start music in the car, read out the weather in the morning, switch lights through Home Assistant, or build your own floating panel. It has 418 actions and 152 triggers, reads Tasker projects, and works on phones, foldables and tablets.

## Screenshots

| Your flows | A flow | A task |
|:---:|:---:|:---:|
| <img src="docs/images/flows.png" width="250" alt="Flowrivo's list of flows, such as Quiet nights, Arriving home and In the car"> | <img src="docs/images/flow.png" width="250" alt="Flow editor with When, Do and After, and triggers joined with any of and all of"> | <img src="docs/images/task.png" width="250" alt="Task editor with If, Otherwise and For each steps drawn as a line"> |

| Screen designer | What you designed | Recipes |
|:---:|:---:|:---:|
| <img src="docs/images/designer.png" width="250" alt="Screen designer with a preview above the list of elements"> | <img src="docs/images/panel.png" width="250" alt="A home panel with light switches, a slider, heating and a tea timer, made in Flowrivo"> | <img src="docs/images/recipes.png" width="250" alt="Ready-made automation recipes, sorted by topic"> |

| Dark theme | Built-in reference | Updates itself |
|:---:|:---:|:---:|
| <img src="docs/images/flows-dark.png" width="250" alt="Flowrivo in dark theme"> | <img src="docs/images/reference.png" width="250" alt="Searchable reference of all 418 actions and 152 triggers"> | <img src="docs/images/about.png" width="250" alt="About page with the update check"> |

## What you can automate

- **Quiet nights:** Do Not Disturb and a dim screen from 22:30 to 7:00, everything back to normal in the morning
- **Arriving home:** ringer up and hall light on when the phone joins your Wi-Fi
- **In the car:** volume, music and maps when the car's Bluetooth connects, paused when you park
- **Low battery:** a dimmer screen and a reminder below 20 percent
- **Morning briefing:** weather and first appointment, read out loud
- **Anything with a web address:** webhooks in, HTTP requests out, MQTT and Home Assistant

## Features

**Triggers.** Time, sunrise, places, Wi-Fi, Bluetooth, apps, notifications, texts, calls, battery, sensors, gestures, NFC tags, files, calendar, web requests and more. Join them with *all of*, *any of*, *exactly one of* and *none of*, nested as deep as you like.

**Actions.** Sound, display, network, files, media, calls and messages, notifications, dialogs, screen taps and reading, variables, JSON, JavaScript, Java, shell, encryption, AI with your own key, Google Drive. Steps can wait, repeat, branch, retry, or run another task when they fail.

**Your own screens.** Design pages, dialogs, floating panels, bottom sheets, home screen widgets and screen savers from 33 kinds of elements. Add quick settings tiles and device controls.

**Easy to get right.** Every flow reads as a plain sentence. Step through a task and watch its values, try it without changing anything, and see later why a flow ran, or why it didn't. Undo, earlier versions and daily backups are built in.

**Describe it.** Say in a sentence what you want, and an AI of your choice drafts the flow with your own key. You look through it before anything is saved.

**Make it an app.** Export a project as an app of its own, signed on the phone.

**From a computer.** Edit in the browser on your own Wi-Fi, or let an AI assistant run your tasks over MCP.

## Install

1. Download [Flowrivo.apk](https://github.com/riyadmondol2006/Flowrivo/releases/latest/download/Flowrivo.apk) on your phone and open it.
2. Allow your browser or file manager to install apps when Android asks.
3. On Android 13 and later, accessibility and notification access stay greyed out for apps from a file. Open Flowrivo's **App info**, tap the three dots and choose **Allow restricted settings**.

Flowrivo looks for a new version once a day and tells you. Under **More, About** you can check yourself, and download and install it without leaving the app.

Android keeps some switches for system apps, such as Wi-Fi, mobile data and airplane mode. Flowrivo can use them after you connect one of these, and explains how under **Health check**:

- [Shizuku](https://shizuku.rikka.app/), no computer needed on Android 11 and later
- ADB over Wi-Fi, until the next restart
- root

For secure settings alone, one command from a computer is enough:

```
adb shell pm grant com.riyadm.Flowrivo android.permission.WRITE_SECURE_SETTINGS
```

<details>
<summary>Check the download</summary>

Each release lists the SHA-256 of the file. The signing certificate is always this one:

```
bdf3f2f3d1208d486bd0b7825ad07c6cafbfb94a870f5fc717d63cb2bf8c63f8
```

`apksigner verify --print-certs Flowrivo.apk` shows it.
</details>

## Coming from Tasker

Flowrivo imports Tasker projects, profiles, tasks, scenes and full backups. Everything arrives switched off, with notes on what to look at.

| | In Tasker 6.8 | In Flowrivo |
|---|---|---|
| Actions | 388 | 386, and 74 of its own |
| Events and states | 135 | 134, and 18 of its own |
| Task language | `%variables`, arrays, JSON paths, `If`, `For`, JavaScript, Java | The same names work |

Not everything carries over: TaskerNet links, scenes made in the newer scene editor and some rarely used options don't. The full lists say so plainly: [actions, events and states](docs/PARITY.md) and [everything else](docs/FEATURES.md).

## Questions

**Is Flowrivo free?** Yes. No ads, no paid version, no account. The source code is here under the Apache License 2.0.

**Does it need root?** No. Root or Shizuku only adds the few switches that Android keeps for system apps.

**Does it work without Google Play services?** Yes. Places, sensors and everything else use Android itself. Google Drive steps need a Google account, of course.

**Which phones does it run on?** Android 8.1 to 17, from small phones to tablets and foldables.

**Will it drain my battery?** Flowrivo waits for Android to report changes wherever it can. What has to be looked up, such as places and Wi-Fi scans, is done together, and only every five minutes while the screen is off.

**What leaves my phone?** What your own flows send, and once a day the question whether there's a newer version. [Privacy](docs/PRIVACY.md) has the whole list.

**Is it on Google Play?** No. Downloads are here on GitHub, and the app updates itself.

**Which languages?** English for now.

## Build it yourself

You need JDK 21 and the Android SDK with platform 37.2.

```
git clone https://github.com/riyadmondol2006/Flowrivo.git
cd Flowrivo
./gradlew :app:assembleDebug      # app/build/outputs/apk/debug
./gradlew :core:test :app:testDebugUnitTest
```

Written in Kotlin with Jetpack Compose and Material 3.

- [How it's put together](docs/ARCHITECTURE.md)
- [New features and why they're here](docs/NEW_FEATURES.md)
- [Exporting a project as its own app](docs/EXPORT_APP.md)
- [Checks on a phone or emulator](tools/checks/README.md)
- [How releases are made](docs/RELEASING.md)

[Reports, ideas and code](CONTRIBUTING.md) are welcome. Found it useful? A star helps others find it.

## License

[Apache License 2.0](LICENSE), copyright 2026 riyadmondol2006. [Parts by others](NOTICE).

Flowrivo is an independent app written from scratch. Tasker is a trademark of its owner and is named only to say which files can be imported and how the two compare.
