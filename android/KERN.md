# Maintaining Kern

Kern ships one Android APK. `main` is the fork. [Hex `dev`](https://github.com/anomalyco/hex/tree/dev) is upstream. Other platforms and their workflows stay in the tree to preserve history.

## Build

Use JDK 21, Android SDK 36, Build Tools 36.0.0, NDK 27.2.12479018 and CMake 3.22.1. Set `ANDROID_HOME` to the SDK. The first build needs network access for dependencies and pinned models.

```sh
cd android
./gradlew :app:testOfflineUnitTest :app:assembleOffline
bash scripts/verify-kern.sh app/build/outputs/apk/offline/app-offline-unsigned.apk
```

Output: `app/build/outputs/apk/offline/app-offline-unsigned.apk`. Keep the signing key outside the repo. Verify the final permissions, native libraries and bundled model before signing.

## Take upstream updates

```sh
git remote add upstream https://github.com/anomalyco/hex.git  # once
git fetch upstream dev
git switch -c sync/hex main
git merge upstream/dev
```

Review conflicts, especially keyboard hit areas, permissions, learning and clipboard access. Run the build above. Test typing without microphone access, password fields, light and dark mode, and upgrading from the last signed APK. Merge the tested branch into `main` with its upstream history intact.

## Release

- Keep package `ly.anoma.hex.offline` and the same certificate. Increase the offline version code.
- Confirm the APK has no network permissions, no debugger and no backup. Check 16 KiB alignment and verify the signature with Android build tools.
- Keep secrets, test data and signed artifacts out of Git. Share the APK and SHA-256 together.