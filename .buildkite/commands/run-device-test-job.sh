#!/bin/bash -eu

# Runs the 16 KB device tests on one device in Firebase Test Lab, with the build that start-device-test-jobs.sh shared.
#
# Usage: run-device-test-job.sh <list> <model> <API level> <ID of the job that built the tests>

LIST="$1"
MODEL="$2"
API="$3"
BUILD_JOB="$4"
TASK="runFlankDevice$(tr '[:lower:]' '[:upper:]' <<< "${LIST:0:1}")${LIST:1}"
RESULTS="build/instrumented-tests"

# Leaves one line for summarize-device-test-jobs.sh, also when the run fails or the device never becomes free.
summarize() {
    local reports state="no result"
    reports=$(find "$RESULTS" -name 'test_result_*.xml' 2>/dev/null || true)
    if [ -n "$reports" ]; then
        state="failed"
        # shellcheck disable=SC2086
        if ! grep -L -E "<testsuite [^>]*failures=.0.[^>]*errors=.0." $reports | grep -q .; then
            state="passed"
        fi
    fi
    mkdir -p "$RESULTS/summary"
    printf '%s\t%s\t%s\t%s\n' "$MODEL" "$API" "$state" \
        "$(grep -r -h -o --include=logcat 'NativeLibraryLoadTest: RESULT .*' "$RESULTS" 2>/dev/null \
            | head -1 | cut -d ' ' -f 2- || true)" \
        > "$RESULTS/summary/$MODEL-$API.txt"
}
trap summarize EXIT

"$(dirname "${BASH_SOURCE[0]}")/install-secrets.sh"

echo "--- :buildkite: Downloading the build"
buildkite-agent artifact download "WordPress/build/outputs/apk/**/*.apk" . --step "$BUILD_JOB"

echo "+++ :firebase: Running the $LIST tests on $MODEL, API $API"
# The Test Lab plugin doesn't support the configuration cache.
./gradlew ":WordPress:$TASK" --no-configuration-cache "-PdeviceTestDevice=$MODEL $API"
