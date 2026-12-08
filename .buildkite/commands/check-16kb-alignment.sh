#!/bin/bash -eu

# Fails unless Google's alignment check passes for every 64-bit native library in an APK.

APK="$1"

# The script that https://developer.android.com/guide/practices/page-sizes tells developers to run.
COMMIT="fc2494a2abd7ab21774d03deb09c1362bbb0bba8"
CHECK="$(mktemp -d)/check_elf_alignment.sh"
curl --fail --silent --show-error --location --retry 5 \
    "https://android.googlesource.com/platform/system/extras/+/$COMMIT/tools/check_elf_alignment.sh?format=TEXT" \
    | base64 --decode > "$CHECK"
test "$(sha256sum < "$CHECK" | cut -d" " -f1)" = "c0930b897d70233c0d37ff85f5a22bf049a20a81a2754b323552be7e73c7d298"

# Google's check also verifies how the APK stores its libraries, but only if it finds `zipalign`.
BUILD_TOOLS="$(ls -d "${ANDROID_HOME:-$ANDROID_SDK_ROOT}"/build-tools/* | sort -V | tail -1)"
REPORT="$(PATH="$BUILD_TOOLS:$PATH" bash "$CHECK" "$APK" | sed $'s/\x1b\\[[0-9;]*m//g')"
echo "$REPORT"

# Google's check exits 0 whatever it finds. It also reports 32-bit libraries as unaligned, although
# Google Play does not require those to be aligned, so only the 64-bit ones are counted.
EXPECTED="$(unzip -Z1 "$APK" "lib/arm64-v8a/*.so" "lib/x86_64/*.so" | wc -l | tr -d " ")"
ALIGNED="$(grep --count --extended-regexp "/lib/(arm64-v8a|x86_64)/[^/]+: ALIGNED" <<< "$REPORT" || true)"
STORED_ALIGNED="$(grep --count --extended-regexp "Verification succes+ful" <<< "$REPORT" || true)"
if [ "$EXPECTED" -eq 0 ] || [ "$ALIGNED" -ne "$EXPECTED" ] || [ "$STORED_ALIGNED" -ne 1 ]; then
    echo "Google's check found $ALIGNED of $EXPECTED 64-bit libraries aligned for 16 KB pages."
    [ "$STORED_ALIGNED" -eq 1 ] || echo "It did not confirm that the APK stores them aligned."
    exit 1
fi
echo "All $EXPECTED 64-bit libraries are aligned for 16 KB pages."
