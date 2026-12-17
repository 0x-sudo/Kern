#!/usr/bin/env bash
# Run on the packaged APK so transitive dependencies cannot silently add permissions.
set -euo pipefail
export LC_ALL=C
apk=${1:?Usage: verify-kern.sh APK}
sdk=${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK}
export PATH="$sdk/cmdline-tools/latest/bin:$sdk/build-tools/36.0.0:$PATH"

permissions=$(apkanalyzer manifest permissions "$apk" | sort)
expected='android.permission.MODIFY_AUDIO_SETTINGS
android.permission.RECORD_AUDIO
android.permission.VIBRATE'
if [[ $permissions != "$expected" ]]; then
    printf 'Unexpected permission set:\n%s\n' "$permissions" >&2
    exit 1
fi

manifest=$(apkanalyzer manifest print "$apk")
for field in 'package="ly.anoma.hex.offline"' 'android:allowBackup="false"' \
             'android:usesCleartextTraffic="false"' 'android:permission="android.permission.BIND_INPUT_METHOD"'; do
    grep -Fq "$field" <<<"$manifest" || { echo "Missing $field" >&2; exit 1; }
done
if grep -Fq 'android:debuggable="true"' <<<"$manifest"; then
    echo 'Refusing a debuggable APK' >&2
    exit 1
fi

zipalign -c -P 16 4 "$apk"
hash=$(unzip -p "$apk" assets/whisper-tiny.bin | shasum -a 256)
[[ ${hash%% *} == 818710568da3ca15689e31a743197b520007872ff9576237bda97bd1b469c3d7 ]] ||
    { echo 'Unexpected bundled speech model' >&2; exit 1; }
echo 'Kern: permissions, manifest, alignment and offline speech model verified.'