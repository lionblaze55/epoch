# Releasing

Releases are built and published by GitHub Actions. You change the version number, and the rest happens on its own.

## Steps

1. In `android/app/build.gradle.kts`, raise `versionCode` by one and set `versionName` (for example `1.1.0`).
2. Add a `## [1.1.0]` section to the top of `CHANGELOG.md` saying what changed. This becomes the release notes.
3. Commit and push to `main`.

The **Release** workflow then:

1. runs the Android and web tests,
2. builds the release APK and `Epoch.html`,
3. publishes a release tagged `v1.1.0` with `epoch.apk` and `Epoch.html` attached, the changelog section as notes, and a Ko-fi link.

The **Website** workflow then updates `docs/` so the site shows the new version and APK size, and the browser version on the site matches the release. If a release for that version already exists, nothing happens, so pushing other changes is safe.

To retry a failed release, open the Actions tab, pick **Release** and click **Run workflow**.

## Version numbers

- Last number for fixes only (1.0.1).
- Middle number for new features (1.1.0).
- First number for big changes, especially anything that changes the [file format](File-Format.md) in a way older versions can't read (2.0.0).

## The signing key

Android only installs an update over an existing app if both are signed with the same key. Without a key set up, the workflow signs with a throwaway debug key, so each release would need a reinstall. To sign every release with your own key:

1. Make a key once, and keep the file and passwords somewhere safe (a password manager). It can't be recovered if lost.
   ```sh
   keytool -genkeypair -v -keystore epoch-release.jks -alias epoch -keyalg RSA -keysize 4096 -validity 10000
   ```
2. In the repository's **Settings → Secrets and variables → Actions**, add:
   - `SIGNING_KEYSTORE_BASE64`: the output of `base64 -w0 epoch-release.jks`
   - `SIGNING_STORE_PASSWORD`
   - `SIGNING_KEY_ALIAS` (`epoch` in the example)
   - `SIGNING_KEY_PASSWORD`

For local release builds, put the same values in `android/keystore.properties` (`storeFile`, `storePassword`, `keyAlias`, `keyPassword`). It's git-ignored.
