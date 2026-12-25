#!/usr/bin/env bash
# Signs a release APK with the private key while proving it descends from the old public debug key,
# so phones that already have BandWatch can update in place.
#
# Usage: tools/sign_release.sh UNSIGNED_APK OUTPUT_APK
# Needs: RELEASE_SIGNING_KEY, one line holding "<password>:<base64 of the PKCS12 keystore>".
# The key alias must be "bandwatch", and the password must not contain a colon or whitespace.
set -euo pipefail

unsigned="$1"
output="$2"
: "${RELEASE_SIGNING_KEY:?Set RELEASE_SIGNING_KEY}"

root="$(cd "$(dirname "$0")/.." && pwd)"
# Use the newest Android SDK build tools, or apksigner and zipalign from PATH if there is no SDK.
build_tools=""
if [[ -n "${ANDROID_HOME:-}" && -d "$ANDROID_HOME/build-tools" ]]; then
  build_tools="$(ls -d "$ANDROID_HOME"/build-tools/*/ | sort -V | tail -1)"
fi
apksigner="${build_tools}apksigner"
work="$(mktemp -d)"
trap 'rm -rf "$work"' EXIT

# Pasting can add spaces or line breaks, so drop them before splitting the value.
signing_key="$(printf '%s' "$RELEASE_SIGNING_KEY" | tr -d '[:space:]')"
unset RELEASE_SIGNING_KEY
if [[ "$signing_key" != ?*:?* ]]; then
  echo "ERROR: RELEASE_SIGNING_KEY must look like <password>:<base64 keystore>." >&2
  exit 1
fi
export RELEASE_KEYSTORE_PASSWORD="${signing_key%%:*}"
RELEASE_KEYSTORE="$work/release.keystore"
printf '%s' "${signing_key#*:}" | base64 -d > "$RELEASE_KEYSTORE"

old_key=(--ks "$root/app/debug.keystore" --ks-key-alias androiddebugkey --ks-pass pass:android)
new_key=(--ks "$RELEASE_KEYSTORE" --ks-key-alias bandwatch --ks-pass env:RELEASE_KEYSTORE_PASSWORD)

# The old key may hand over installed data and permissions, and nothing else. Android refuses the
# update without the permission capability, because androidx.core makes the app define its own
# signature permission (DYNAMIC_RECEIVER_NOT_EXPORTED_PERMISSION). Rollback stays off, so an APK
# signed with the public key can never replace a copy signed with the private one.
"$apksigner" rotate --out "$work/lineage" \
  --old-signer "${old_key[@]}" \
  --set-installed-data true --set-shared-uid false --set-permission true \
  --set-rollback false --set-auth false \
  --new-signer "${new_key[@]}"

"${build_tools}zipalign" -f -p 4 "$unsigned" "$work/aligned.apk"

# rotation-min-sdk-version 28 makes every supported Android version (29+) use the new key.
# Older apksigner versions lack the flag because they always rotate from 28.
rotation=()
if "$apksigner" sign --help 2>&1 | grep -q -- --rotation-min-sdk-version; then
  rotation=(--rotation-min-sdk-version 28)
fi
"$apksigner" sign --out "$output" --lineage "$work/lineage" \
  --min-sdk-version 29 ${rotation[@]+"${rotation[@]}"} \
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
