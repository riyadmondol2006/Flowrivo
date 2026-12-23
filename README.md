# Flowrivo

Automation for Android. Tell it **when** something should happen, **what to do**, and what to put back **after**.

- 400+ actions and 150 triggers, from quiet hours to webhooks
- Design your own screens, floating panels, widgets and quick settings tiles
- Imports Tasker projects, profiles, tasks, scenes and backups
- Android 8.1 to 17, phones, foldables and tablets
- No account, no ads, no tracking. [What can leave the phone](docs/PRIVACY.md), and when

## Build

Needs JDK 21 and the Android SDK with platform 37.2.

```
tools/build.sh :app:assembleDebug      # app/build/outputs/apk/debug
tools/build.sh :core:test :app:testDebugUnitTest
tools/build.sh :app:assembleRelease    # signed when keystore.properties exists
```

`keystore.properties` and the `.jks` file are left out of git. Keep a copy somewhere safe: an update signed with another key won't install over the old one.

## First run

Permissions are asked for only when something you make needs them. **More, Health check** shows what's missing and what uses it.

Android keeps some switches for system apps: Wi-Fi, mobile data, Bluetooth, airplane mode, NFC, force stop. Connect one of these to use them:

- [Shizuku](https://shizuku.rikka.app/), no computer needed on Android 11 and later
- ADB over Wi-Fi, until the next restart
- root

For secure settings alone, run this once from a computer:

```
adb shell pm grant com.riyadm.Flowrivo android.permission.WRITE_SECURE_SETTINGS
```

Installed from a file on Android 13 or later? Accessibility and notification access stay greyed out until you open App info, tap the three dots and choose **Allow restricted settings**.

## More

- [How it's put together](docs/ARCHITECTURE.md)
- [Actions, events and states compared with Tasker](docs/PARITY.md)
- [Everything else compared with Tasker](docs/FEATURES.md)
- [Exporting a project as its own app](docs/EXPORT_APP.md)
- [New features and why they're here](docs/NEW_FEATURES.md)

Flowrivo is an independent app written from scratch. Tasker is a trademark of its owner and is named only to say which files can be imported.
