#!/usr/bin/env bash
set -euo pipefail
umask 077
[[ -n "$LINKKEEP_RELEASE_P12" && -n "$LINKKEEP_RELEASE_PASSWORD" && -n "$VERSION" ]]
tools="$ANDROID_HOME/build-tools/35.0.0"
dir=$(mktemp -d "$RUNNER_TEMP/linkkeep.XXXXXXXX")
trap 'rm -rf -- "$dir"' EXIT
printf '%s' "$LINKKEEP_RELEASE_P12" | base64 --decode > "$dir/identity.p12"
unset LINKKEEP_RELEASE_P12
expected=$(cat signing/android-cert.sha256)
[[ "$expected" =~ ^[a-f0-9]{64}$ ]]
keytool -exportcert -keystore "$dir/identity.p12" -storetype PKCS12 -alias linkkeep \
  -storepass:env LINKKEEP_RELEASE_PASSWORD -file "$dir/cert.der"
printf '%s  %s\n' "$expected" "$dir/cert.der" | sha256sum -c -
"$tools/zipalign" -P 16 -f 4 unsigned.apk "$dir/aligned.apk"
"$tools/apksigner" sign --ks "$dir/identity.p12" --ks-type PKCS12 --ks-key-alias linkkeep \
  --ks-pass env:LINKKEEP_RELEASE_PASSWORD --key-pass env:LINKKEEP_RELEASE_PASSWORD \
  --out "$dir/signed.apk" "$dir/aligned.apk"
"$tools/apksigner" verify --verbose --print-certs "$dir/signed.apk" | tee "$dir/verification"
[[ $(grep -c 'certificate SHA-256 digest:' "$dir/verification") == 1 ]]
grep -Fx "Signer #1 certificate SHA-256 digest: $expected" "$dir/verification"
"$tools/zipalign" -c -P 16 4 "$dir/signed.apk"
mv "$dir/signed.apk" "AirLace-v$VERSION-release.apk"

version_code=$(sed -n 's/^ *versionCode \([0-9][0-9]*\)/\1/p' app/build.gradle)
[[ "$version_code" =~ ^[0-9]+$ ]]
python3 tools/update-envelope.py --version "$VERSION" --code "$version_code" \
  --tag "airlace-v$VERSION-preview" --apk "AirLace-v$VERSION-release.apk" \
  --exe AirLace-Windows-x64.exe --cert "$dir/cert.der" --identity "$dir/identity.p12" \
  --output AirLace-update.json
unset LINKKEEP_RELEASE_PASSWORD
