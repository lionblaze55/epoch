# android

The Android app. Kotlin and Jetpack Compose. Open this folder (not the repository root) in Android Studio.

```sh
echo "sdk.dir=/path/to/Android/Sdk" > local.properties    # or set ANDROID_HOME
./gradlew testDebugUnitTest     # all tests; no device needed
./gradlew assembleDebug         # → app/build/outputs/apk/debug/
./gradlew assembleRelease       # optimised build
```

The code is under `app/src/main/java/app/epoch/budget/`:

| | |
|---|---|
| `core/` | The shared budget logic (`Ledger.kt`, twin of the browser's `core.js`) and the clock |
| `data/` | Reading and writing the folder, settings, the update check, backups |
| `ui/` | The view model and one file per screen |
| `widget/` | The home screen widget and Quick Settings tile |

Each file starts with a comment describing it. See the [Developer guide](../docs/wiki/Developer-Guide.md) and the [Code tour](../docs/wiki/Code-Tour.md).
