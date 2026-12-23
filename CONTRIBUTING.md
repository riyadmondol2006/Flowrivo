# Helping out

Reports and ideas are as welcome as code.

- **Something doesn't work:** [open an issue](https://github.com/riyadmondol2006/Flowrivo/issues/new/choose). The run's own page helps most: open **Activity**, tap the run, then **Share these steps**. Look through it first and take out anything private.
- **Something from Tasker didn't import well:** attach the exported task or profile, if you're fine with others reading it.

## Changing code

You need JDK 21 and the Android SDK with platform 37.2.

```
./gradlew :core:test :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
```

Start with [how it's put together](docs/ARCHITECTURE.md), which also has the house rules. New actions and triggers declare their own form, so a few lines are usually enough. `tools/parity.sh` renews the comparison with Tasker afterwards. The [live checks](tools/checks/README.md) try everything on an emulator.

Flowrivo is written from scratch. Please don't bring in code, texts or artwork from other apps.

By sending a change you agree that it's published under the [Apache License 2.0](LICENSE).
