#!/bin/bash -eu

# Runs the 16 KB device tests in Firebase Test Lab. This costs money: see config/device-tests for the devices.
#
# Usage: run-device-tests.sh <access|load|rehearsal|editor> [library group]
#
# The library group picks the legacy editor's native libraries. Leave it out for this branch's, or use `none` for the
# ones that trunk ships.

LIST="$1"
GROUP="${2:-}"
TASK="runFlankDevice$(tr '[:lower:]' '[:upper:]' <<< "${LIST:0:1}")${LIST:1}"
GROUP_OPTION=()
[ -z "$GROUP" ] || GROUP_OPTION=("-PrebuiltLibrariesGroup=$GROUP")

"$(dirname "${BASH_SOURCE[0]}")/install-secrets.sh"

echo "--- :android: Building the app and the tests"
# Skips the lint check that release-like builds run, which adds about two minutes.
./gradlew :WordPress:assembleJetpackDeviceTest :WordPress:assembleJetpackDeviceTestAndroidTest \
    -x :WordPress:lintVitalJetpackDeviceTest \
    ${GROUP_OPTION[@]+"${GROUP_OPTION[@]}"}

echo "+++ :firebase: Running the $LIST tests"
# The Test Lab plugin doesn't support the configuration cache.
./gradlew ":WordPress:$TASK" --no-configuration-cache ${GROUP_OPTION[@]+"${GROUP_OPTION[@]}"}
