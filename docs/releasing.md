# Making a release

Releases are on GitHub, and [Obtainium](https://github.com/ImranR98/Obtainium) installs and updates the app from there.
Pushing a version tag starts the [release job](../.github/workflows/release.yml). It builds the APKs, signs them and
puts them in a draft, which nobody else sees until it's published.

## For each version

1. In `app/build.gradle.kts`, change `versionName` and raise `versionCode` by 1. Merge that, and wait for CI on `main`.
   The first release, 0.1.0, already has the right numbers.
2. Tag what's on GitHub's `main`, with a `v` before the version:

   ```
   git fetch origin
   git tag v0.1.0 origin/main
   git push origin v0.1.0
   ```

3. When the job "Release" is done, open the draft under [Releases](https://github.com/AnDr3w7911/hitokoma/releases). Its
   notes are the titles of the merged pull requests. Edit them for the people who use the app.
4. Check that it has three APKs and the mapping file. Install the APK for `arm64-v8a` on a phone, over the last version,
   and open a book. CI doesn't run the app, and this also shows that the key is still the same.
5. Publish it. Don't mark it as a pre-release, because Obtainium skips those.

If a download or an upload fails, such as with "Too Many Requests", delete the draft if there is one. Then pick "Re-run
failed jobs" on the job's page.

If the job stops because the tag and the version differ, or the tag is on the wrong commit, delete the draft if there is
one, and the tag. Then start again from step 2, or from step 1 if the version is what's wrong:

```
git tag -d v0.1.0
git push origin --delete v0.1.0
```

Don't do that once a version is published. Release a new one instead.

The mapping file is for crash reports. R8 shortens the names in the code, and this file turns them back into the real
ones. Each version has its own.

## Setting up the key, once

Android only installs an update that's signed with the same key. **If the key or its password is lost, nobody can update
the app anymore:** they'd have to uninstall it and install a new one. If someone else gets both, they can make updates
that phones accept.

1. Make the key, outside the repository. It asks for a password; use only letters and digits. Everyone can see the name
   after `CN=` in each APK, and it can't be changed later.

   ```
   keytool -genkeypair -storetype PKCS12 -keystore "$HOME/hitokoma-release.p12" -alias hitokoma -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=AnDr3w7911"
   ```

2. Save a copy of the file and its password where you'd still have them if the computer broke.
3. On GitHub, under Settings, Environments, make an environment called `release`. Under "Deployment branches and tags",
   pick "Selected branches and tags" and add a rule of the type "Tag" for `v*`. Do this before the next step. Then only a
   version tag gets the key, and pull requests never do.
4. Save the key and its password there. These are for PowerShell, and the second one asks for the password:

   ```
   [Convert]::ToBase64String([IO.File]::ReadAllBytes("$HOME/hitokoma-release.p12")) | gh secret set KEYSTORE_BASE64 --env release --repo AnDr3w7911/hitokoma
   gh secret set KEYSTORE_PASSWORD --env release --repo AnDr3w7911/hitokoma
   ```

The job that builds the app has no access to the key, because Gradle runs code from every plugin. A second job signs the
APKs, and runs nothing from the repository.
