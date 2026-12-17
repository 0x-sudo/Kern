#!/usr/bin/env bash
# Run on the packaged APK so transitive dependencies cannot silently add permissions.
set -euo pipefail
export LC_ALL=C
apk=${1:?Usage: verify-kern.sh APK}
sdk=${ANDROID_HOME:?Set ANDROID_HOME to your Android SDK}
export PATH="$sdk/cmdline-tools/latest/bin:$sdk/build-tools/36.0.0:$PATH"

permissions=$(apkanalyzer manifest permissions "$apk" | sort)
expected='android.permission.INTERNET
android.permission.MODIFY_AUDIO_SETTINGS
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
files=$(unzip -Z1 "$apk")
if grep -Eq '^assets/(whisper-tiny\.bin|speed-test\.wav|typing/(de|es|fr|it|nb|pt)\.)|\.(gguf|zip)$' <<<"$files"; then
    echo 'Unexpected optional pack or diagnostics clip' >&2; exit 1
fi
for asset in en.hextm en.valid en.capitals en.spellings SHA256SUMS never-suggest.tsv; do
    grep -Fxq "assets/typing/$asset" <<<"$files" || { echo "Missing $asset" >&2; exit 1; }
done
[[ $(wc -c < "$apk") -lt 27000000 ]] || { echo 'Kern exceeds 27 MB' >&2; exit 1; }
echo 'Kern: permissions, manifest, alignment, base assets and size verified.'
