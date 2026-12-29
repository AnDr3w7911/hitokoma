# Hitokoma

Native Android comic reader for a Komga server. [README.md](README.md) covers what it does, the modules and how
detection works.

## Who decides

The maintainer leads: they own the architecture, the choice of libraries and code review. Ask before adding a library or
changing how the modules fit together. Commit, push or open a pull request only when asked.

## Working on an issue

[The board](https://github.com/users/AnDr3w7911/projects/1) shows what's being worked on. Keep an issue's status up to
date along the way, without being asked:

1. **In progress:** set it before writing any code.
2. **In review:** set it once the pull request passes CI and is ready for the maintainer to read. A draft counts. Put
   "Closes #N" in its description.
3. **Done:** GitHub sets this when the pull request is merged. Setting it by hand closes the issue.

If the work stops before it's finished, put the issue back to **To do**. To set a status:

```
gh project item-edit 1 --owner AnDr3w7911 --url <issue URL> --field Status --value "In progress"
```

New issues don't get on the board by themselves, so create them with `gh issue create --project Hitokoma`. Both commands
need `gh` to have the `project` permission.

## Never in this repo

Treat everything here as public, because old commits stay readable. So never commit:

- **Comic pages, covers or books.** They're copyrighted. Tests draw their own images.
- **Detection models.** They're downloaded, not committed.
- **API keys, or anything about a real server,** such as its address or what's in its library.
- **Built APKs.**
- **A personal email address.** Commits use the GitHub no-reply address. In a new clone, set `user.email` to it before
  the first commit.

`.gitignore` catches most of these. Don't force past it. The prototype that tested detection holds real comic pages:
its code can be reused here, but never its pages.

## Build and test

```
./gradlew assembleDebug testDebugUnitTest :app:lintDebug :data:local:assembleDebugAndroidTest :app:assembleRelease
```

CI runs the same command. It needs the Android SDK, from `ANDROID_HOME` or `local.properties`, and JDK 25. An older JDK
can start Gradle, which then downloads 25 to run on.

That command and CI only compile the test of the API key's encryption, because only a device has the Android Keystore.
After changing `:data:local`, run it with a phone or emulator connected:

```
./gradlew :data:local:connectedDebugAndroidTest
```

The release build at the end is unsigned, so it needs no key. R8 shrinks it, which can break code that's looked up by
name, such as from native code. CI doesn't run the app, so try a release build on an emulator after adding or updating a
library. Android only installs a signed one. To sign it with your debug key, use `apksigner` from the SDK's
`build-tools`:

```
apksigner sign --ks ~/.android/debug.keystore --ks-pass pass:android --out build/release.apk app/build/outputs/apk/release/app-x86_64-release-unsigned.apk
```

The real key only signs in the release job, which a version tag starts. [docs/releasing.md](docs/releasing.md) has the
steps. Never read the key or ask for its password, and only push a tag or publish a release when the user says so.

CI also skips the test that compares panel detection with the prototype, because it needs the models and real comic
pages. After changing how `:detection` finds panels or balloons, run it with folders from outside this repo:

```
./gradlew :detection:testDebugUnitTest -Pmodels=<folder> -Ppages=<folder>
```

The first has `rf-detr-nano.onnx` and `detector-v4-s_int8.onnx`. The second has `expected.tsv` and a `pages` folder,
like the prototype's `app/src/main/assets`.

On a phone, update with `adb install -r`. Each processor type has its own APK, and most phones need the one for
`arm64-v8a`. A debug build is an app of its own, "Hitokoma Debug", next to a release. Uninstalling the app also removes
the saved server and API key from the phone, but leaves the key in Komga.

## Rules for the code

- **Komga:** read [docs/komga-api.md](docs/komga-api.md) before changing `:data:komga` or how images load. Add to it
  when Komga does something surprising, and make `FakeKomga` in the app's tests do the same.
- **The API key and password** go only to the server they belong to, over HTTPS. Keep them out of logs, error text,
  `toString`, saved state and navigation routes. The password is never stored, not even encrypted: it's in memory while
  signing in, to make an API key, and nowhere else. The one exception to HTTPS is deliberate: debug builds accept
  `http://localhost`, for a test server reached through `adb reverse`.
- **Keys in Komga:** only remove a key the app made itself. One the user pasted in may be in use elsewhere.
- **Detection never gets in the way of reading.** If it fails or isn't sure, show the whole page.
- **ONNX Runtime's telemetry stays off.** It's on by default and starts with the app. `:detection` turns it off in its
  manifest, in `Models.kt`, and in `build.gradle.kts` for the tests. Check all three when updating it.
- **Licenses:** the app lists its libraries under "Licenses". The build collects them, but the texts and the models come
  from `app/licenses`, so that it needs no internet. `LicensesTest` fails if a text is missing. When updating ONNX Runtime,
  put the new version's `LICENSE` and `ThirdPartyNotices.txt` in `onnxruntime.json` there.
- **Some versions are held back on purpose.** Compose and Coil stay where they are until the project moves to SDK 37.1.
  The comments in [libs.versions.toml](gradle/libs.versions.toml) say why, and lint's "newer version" warnings for them
  are expected. For anything else lint says is out of date, mention it and ask before updating.
