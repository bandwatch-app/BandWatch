#!/usr/bin/env bash
# Signs a release APK with the private key while proving it descends from the old public debug key,
# so phones that already have BandWatch can update in place.
#
# Usage: tools/sign_release.sh UNSIGNED_APK OUTPUT_APK
# Needs: RELEASE_KEYSTORE (path) and RELEASE_KEYSTORE_PASSWORD. The key alias must be "bandwatch".
set -euo pipefail

unsigned="$1"
output="$2"
: "${RELEASE_KEYSTORE:?Set RELEASE_KEYSTORE}"
: "${RELEASE_KEYSTORE_PASSWORD:?Set RELEASE_KEYSTORE_PASSWORD}"
export RELEASE_KEYSTORE_PASSWORD

root="$(cd "$(dirname "$0")/.." && pwd)"
build_tools="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)"
apksigner="${build_tools}apksigner"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

old_key=(--ks "$root/app/debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android)
new_key=(--ks "$RELEASE_KEYSTORE" --ks-key-alias bandwatch --ks-pass env:RELEASE_KEYSTORE_PASSWORD)

# The old key may hand over installed data, and nothing else. Rollback stays off, so an APK signed
# with the public key can never replace a copy signed with the private one.
"$apksigner" rotate --out "$work/lineage" \
  --old-signer "${old_key[@]}" \
  --set-installed-data true --set-shared-uid false --set-permission false \
  --set-rollback false --set-auth false \
  --new-signer "${new_key[@]}"

"${build_tools}zipalign" -f -p 4 "$unsigned" "$work/aligned.apk"

# rotation-min-sdk-version 28 makes every supported Android version (29+) use the new key.
"$apksigner" sign --out "$output" --lineage "$work/lineage" \
  --min-sdk-version 29 --rotation-min-sdk-version 28 \
  "${old_key[@]}" --next-signer "${new_key[@]}" \
  "$work/aligned.apk"

fingerprint() {
  keytool -exportcert -keystore "$1" -alias "$2" -storepass "$3" 2>/dev/null | sha256sum | cut -d' ' -f1
}
expected="$(fingerprint "$RELEASE_KEYSTORE" bandwatch "$RELEASE_KEYSTORE_PASSWORD")"
for sdk in 29 32 33 35; do
  certs="$("$apksigner" verify --print-certs --min-sdk-version "$sdk" --max-sdk-version "$sdk" "$output")"
  if ! grep -q "certificate SHA-256 digest: $expected" <<<"$certs"; then
    echo "ERROR: Android API $sdk would not see the private key:" >&2
    echo "$certs" >&2
    exit 1
  fi
done
"$apksigner" lineage --in "$output" --print-certs -v
echo "Signed $output with the private key ($expected)."
