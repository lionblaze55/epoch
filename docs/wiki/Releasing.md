# Releasing

Every release is signed with the same permanent key, so a new version installs over the old one. Releases are published on GitHub from a build signed with that key, so each APK can be traced to the commit it was built from.

## Making a release

1. Add a section for the new version at the top of `CHANGELOG.md`, for example `## [1.2.0] - 2027-01-10`, followed by what changed. This becomes the release notes.
2. In `android/app/build.gradle.kts`, raise `versionCode` by one and set `versionName` to the same version.
3. Commit and push to `main`.
4. Publish it, in one of two ways (below).

Either way, a version that already has a release is never published twice, so pushing other changes is safe.

### From a signed build (how it's done now)

Run:

```sh
tools/drop-release.sh
```

It builds `Epoch.html` and the release APK signed with the release key, then force-pushes both to the `apk-drop` branch, together with the version and the `main` commit they were built from. It stops instead if there's no release key, if you have uncommitted changes, or if the commit isn't pushed yet, so a throwaway-signed or mismatched APK can't go out.

The **Publish APK** workflow on that branch (`tools/publish-apk.yml`, which the script copies onto the branch) then:

1. creates the tag `v1.2.0` on the commit the build came from,
2. publishes a GitHub release with `epoch.apk`, `Epoch.html` and `SHA256SUMS.txt`, the changelog section as notes, install instructions, the APK's checksum and the Ko-fi link,
3. starts the **Website** workflow, so the site shows the new version and APK size.

The `apk-drop` branch only ever holds the latest drop, so it doesn't grow. Don't edit it by hand.

### Fully on GitHub

If the signing key is stored in the repository secrets (below), the **Release** workflow (`.github/workflows/release.yml`) does everything by itself whenever `versionName` changes on `main`: runs the tests, builds, signs, publishes and updates the website. Without the secrets it skips quietly and leaves releasing to the drop. To retry it, open the Actions tab, pick **Release** and click **Run workflow**.

## Version numbers

- Last number for fixes only (1.1.1).
- Middle number for new features (1.2.0).
- First number for big changes, especially anything that changes the [file format](File-Format.md) in a way older versions can't read (2.0.0).

## The signing key

Android only installs an update over an existing app if both are signed with the same key. Epoch's release key is `epoch-release.jks` (alias `epoch`).

**Keep a backup of it and its password somewhere safe**, such as a password manager or an encrypted drive. If it's lost, the next version can't update existing installs, and everyone would have to uninstall and reinstall. Never commit it: `*.jks` and `keystore.properties` are git-ignored.

For local builds and `tools/drop-release.sh`, point Gradle at the key with `android/keystore.properties`:

```properties
storeFile=/path/to/epoch-release.jks
storePassword=...
keyAlias=epoch
keyPassword=...
```

or with the environment variables `EPOCH_KEYSTORE` (path to the file), `EPOCH_STORE_PASSWORD`, `EPOCH_KEY_ALIAS` and `EPOCH_KEY_PASSWORD`. Without either, release builds use the debug key, which is fine for testing on your own phone but can't be published.

For the fully-on-GitHub route, add these in the repository's **Settings → Secrets and variables → Actions**:

| Secret | What it is |
|---|---|
| `SIGNING_KEYSTORE_BASE64` | The keystore file, base64-encoded (`base64 -w0 epoch-release.jks`) |
| `SIGNING_STORE_PASSWORD` | Keystore password |
| `SIGNING_KEY_ALIAS` | Key alias (`epoch`) |
| `SIGNING_KEY_PASSWORD` | Key password |

To check which key an APK was signed with:

```sh
keytool -printcert -jarfile epoch.apk
```

Epoch's release key has the SHA-256 fingerprint `8C:2B:07:27:34:B0:FA:00:C0:48:9B:D9:09:F4:8F:04:AC:FA:B3:B1:2C:46:E3:29:35:93:8D:42:36:D0:36:A4`.
