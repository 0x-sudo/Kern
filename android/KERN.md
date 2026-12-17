# Maintaining Kern

Kern ships one Android APK. `main` is the fork. [Hex `dev`](https://github.com/anomalyco/hex/tree/dev) is upstream. Other platforms and their workflows stay in the tree to preserve history.

## Build

Use JDK 21, Android SDK 36, Build Tools 36.0.0, NDK 27.2.12479018 and CMake 3.22.1. Set `ANDROID_HOME` to the SDK. The first build needs network access for dependencies and pinned native sources.

```sh
cd android
./gradlew :app:testOfflineUnitTest :app:assembleOffline
bash scripts/verify-kern.sh app/build/outputs/apk/offline/app-offline-unsigned.apk
```

Output: `app/build/outputs/apk/offline/app-offline-unsigned.apk`. Keep the signing key outside the repo. Verify the final permissions, native libraries, size and base assets before signing.

## Optional packs

[Kern data packs](https://github.com/0x-sudo/Kern/actions/workflows/kern-packs.yml) publishes data separately on a new `packs-vN` tag. Keep existing releases intact. The workflow checks dictionary sources and pinned model hashes, then publishes licenses and checksums. Pin the **published ZIPs** by size and SHA-256 in `DictionaryPacks.kt` (ZIP timestamps vary). Update the release path in `PackTransfer.kt`. Check all ten files before shipping a new app. Network permission applies to the entire APK. Keep network calls restricted to user-approved pack transfers.

## Take upstream updates

```sh
git remote add upstream https://github.com/anomalyco/hex.git  # once
git fetch upstream dev
git switch -c sync/hex main
git merge upstream/dev
```

Review conflicts, especially keyboard hit areas, permissions, learning and clipboard access. Run the build above. Test typing without microphone access, password fields, light and dark mode, and upgrading from the last signed APK. Merge the tested branch into `main` with its upstream history intact.

## Publish a signed APK

[The APK workflow](https://github.com/0x-sudo/Kern/actions/workflows/kern-apk.yml) runs for app, build, sound, fixture and workflow changes. README and screenshot edits alone skip the build.

- **[Nightly](https://github.com/0x-sudo/Kern/releases/tag/nightly):** Successful pushes and manual builds on `main` refresh one signed prerelease. Only the `nightly` tag moves. Older reruns cannot replace a newer Nightly.
- **[Stable](https://github.com/0x-sudo/Kern/releases/latest):** Only a version tag publishes a stable APK.
- **Pull requests and other manual runs:** Build only. The unsigned artifact expires after 7 days.

Both channels use the same package and signing key. Switching back to an older version may require uninstalling Kern, which deletes local data.

### One-time setup

Add two [repository secrets for Actions](https://github.com/0x-sudo/Kern/settings/secrets/actions):

| Name | Value |
| --- | --- |
| `KERN_KEYSTORE_BASE64` | The existing PKCS#12 keystore encoded as one line of Base64. |
| `KERN_KEYSTORE_PASSWORD` | Its password, without a trailing newline. |

The key alias is `private`. The key and keystore use the same password. The workflow checks the original certificate fingerprint to keep Android upgrades working. Keep an offline backup of the key. Limit write access and protect `main` and `v*` tags. Anyone who can change workflows can put repository secrets at risk.

### Cut a stable release

1. For each update, increase the offline version code and change `versionName` in `android/app/build.gradle.kts`. Keep `ly.anoma.hex.offline`.
2. Check the green build on `main`. Test upgrades, typing with microphone access denied, and Shield.
3. Tag the tested commit. Use `v` plus `versionName`, without the `-kern` suffix. Example for `0.2.3-kern`:

```sh
git fetch origin main
git tag v0.2.3 origin/main
git push origin refs/tags/v0.2.3
```

The tag triggers a fresh build. A separate runner checks the commit belongs to `main` and verifies the unsigned APK hash. It signs the APK, checks its certificate and alignment, then publishes `Kern.apk` and `SHA256SUMS`. If secrets are missing, add them and rerun the failed job. Never move a published version tag.
