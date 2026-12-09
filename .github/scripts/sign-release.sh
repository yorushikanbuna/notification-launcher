#!/usr/bin/env bash
set -euo pipefail

build_tools="$ANDROID_HOME/build-tools/35.0.0"
unsigned=app/build/outputs/apk/release/app-release-unsigned.apk
apk="$RUNNER_TEMP/notification-launcher-$RELEASE_TAG.apk"

badging=$("$build_tools/aapt" dump badging "$unsigned")
version=$(sed -n "s/^package:.* versionName='\([^']*\)'.*/\1/p" <<< "$badging")
if [[ "$RELEASE_TAG" != "v$version" || -z "$version" ]]; then
    echo "Release tag $RELEASE_TAG does not match APK version $version." >&2
    exit 1
fi
if grep -q '^application-debuggable' <<< "$badging"; then
    echo 'The release APK is debuggable.' >&2
    exit 1
fi
grep -E '^(package:|sdkVersion:|targetSdkVersion:)' <<< "$badging"

: "${ANDROID_RELEASE_KEYSTORE:?Missing release keystore secret}"
: "${ANDROID_RELEASE_PASSWORD:?Missing release password secret}"
keystore=$(mktemp "$RUNNER_TEMP/release-keystore.XXXXXX")
trap 'rm -f -- "$keystore"' EXIT
printf '%s' "$ANDROID_RELEASE_KEYSTORE" | base64 --decode > "$keystore"
unset ANDROID_RELEASE_KEYSTORE

# AGP aligns the unsigned release APK during packaging.
"$build_tools/zipalign" -c -P 16 4 "$unsigned"
"$build_tools/apksigner" sign --ks "$keystore" --ks-type PKCS12 \
    --ks-key-alias notification-launcher --ks-pass env:ANDROID_RELEASE_PASSWORD \
    --out "$apk" "$unsigned"
"$build_tools/apksigner" verify --verbose --print-certs "$apk"
