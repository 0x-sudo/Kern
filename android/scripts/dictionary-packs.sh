#!/usr/bin/env bash
# Build the six data-only archives. No code, directories or user files in a pack.
set -euo pipefail
export LC_ALL=C TZ=UTC
mkdir -p "${1:?Usage: dictionary-packs.sh OUTPUT_DIR}"
dest=$(cd "$1" && pwd)
cd "$(dirname "$0")/../app/src/main/assets/typing"
shasum -a 256 -c SHA256SUMS
for lang in de es fr it nb pt; do
    output="$dest/$lang.zip"
    files=("$lang.hextm" "$lang.valid")
    if [[ -f $lang.capitals ]]; then files+=("$lang.capitals"); fi
    rm -f "$output"
    zip -qX9 "$output" "${files[@]}"
    unzip -tq "$output"
done
