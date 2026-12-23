# Releasing

Every push to `main` becomes a release by itself. `.github/workflows/release.yml` runs the tests and lint, builds the app, signs it, and publishes it on the [releases page](https://github.com/riyadmondol2006/Flowrivo/releases). Phones that have Flowrivo find it there within a day, or at once with **More, About, Check for updates**.

A release holds `Flowrivo.apk`, the same file with the version in its name, `SHA256SUMS.txt`, and `update.json`, which is what the app reads. Don't take that one away.

A push that only changes the documents becomes a release as well. Write `[skip ci]` in the commit message when it shouldn't.

## The version

`1.0.270` is `major.minor` from [version.properties](../version.properties), and the number of commits. The number of commits is also Android's version code, so it only ever goes up. Raise `major` or `minor` by hand when a release deserves it.

Don't rewrite the history of `main`. Fewer commits would mean a lower number, and phones refuse to go back.

## The signing key

Four repository secrets hold it, under **Settings, Secrets and variables, Actions**:

| Secret | What goes in |
|---|---|
| `KEYSTORE_BASE64` | The key file as text, from `base64 -w0 your-key.jks` |
| `KEYSTORE_PASSWORD` | The password of the file |
| `KEY_ALIAS` | The name of the key in it |
| `KEY_PASSWORD` | The password of the key |

It's the key all of the owner's apps are signed with, and its fingerprint is in the [README](../README.md#install). It never goes into git. **Keep a copy of it somewhere safe.** Android installs an update only when it's signed with the same key as the app that's there. Without the key nobody can update any more, and has to uninstall first.

Without the secrets the tests still run, and nothing is released. To try the key without a new version, open **Actions, Build and release, Run workflow**.

A release signed with another key than the one before is refused, because nobody could install it. If the key really has to change, delete the older releases first and tell people to make a backup, uninstall and install again.

## By hand

To sign on your own computer, put a file called `keystore.properties` next to `settings.gradle.kts`. Git leaves it out.

```
storeFile=/path/to/your-key.jks
storePassword=
keyAlias=
keyPassword=
```

Then:

```
tools/build.sh :app:assembleRelease
tools/release.sh app/build/outputs/apk/release/app-release.apk
```

The second line needs the [GitHub CLI](https://cli.github.com), signed in. `DRY=1` in front only shows the text of the release.
