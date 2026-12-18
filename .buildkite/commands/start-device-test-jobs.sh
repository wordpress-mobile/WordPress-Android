#!/bin/bash -eu

# Builds the 16 KB device tests once, then adds a CI job for each device in a list. One busy phone then can't hold up
# the others, and each result is kept as soon as its device finishes. Every job costs money: see config/device-tests.
#
# Usage: start-device-test-jobs.sh <list>

LIST="$1"
COMMANDS="$(dirname "${BASH_SOURCE[0]}")"
# How many devices are tested at once. Their jobs have a low priority, so other builds go first.
AT_ONCE=10

"$COMMANDS/install-secrets.sh"

echo "--- :android: Building the app and the tests"
# Skips the lint check that release-like builds run, which adds about two minutes.
./gradlew :WordPress:assembleJetpackDeviceTest :WordPress:assembleJetpackDeviceTestAndroidTest \
    -x :WordPress:lintVitalJetpackDeviceTest

echo "--- :buildkite: Sharing the build with the device jobs"
buildkite-agent artifact upload "WordPress/build/outputs/apk/jetpack/deviceTest/*.apk"
buildkite-agent artifact upload "WordPress/build/outputs/apk/androidTest/jetpack/deviceTest/*.apk"

echo "--- :pipeline: Adding a job for each device"
# shellcheck source=/dev/null
source "$COMMANDS/../shared-pipeline-vars"

{
    cat <<EOF
agents:
  queue: "android"

steps:
  - group: ":firebase: $LIST: one job for each device"
    key: "$LIST-devices"
    steps:
EOF
    grep -v -e '^#' -e '^$' "config/device-tests/$LIST.txt" | while read -r MODEL API; do
        cat <<EOF
      - label: ":firebase: $MODEL, API $API"
        command: ".buildkite/commands/run-device-test-job.sh $LIST $MODEL $API $BUILDKITE_JOB_ID"
        plugins: ["$CI_TOOLKIT"]
        artifact_paths:
          - "build/instrumented-tests/**/*"
        concurrency: $AT_ONCE
        concurrency_group: "wordpress-android/device-test-jobs"
        priority: -1
        retry:
          automatic: false
        timeout_in_minutes: 20
EOF
    done
    cat <<EOF
  - label: ":memo: $LIST: summary"
    command: ".buildkite/commands/summarize-device-test-jobs.sh $LIST"
    depends_on:
      - step: "$LIST-devices"
        allow_failure: true
EOF
} | buildkite-agent pipeline upload
