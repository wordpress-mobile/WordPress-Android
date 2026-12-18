#!/bin/bash -eu

# Adds one summary of the per-device jobs to the build page, and fails if a device failed the tests.
#
# Usage: summarize-device-test-jobs.sh <list>

LIST="$1"
SUMMARIES="build/instrumented-tests/summary"

buildkite-agent artifact download "$SUMMARIES/*.txt" . || true

# One line per device in the list: model, API level, state, detail.
RESULTS=$(grep -v -e '^#' -e '^$' "config/device-tests/$LIST.txt" | while read -r MODEL API; do
    cat "$SUMMARIES/$MODEL-$API.txt" 2>/dev/null || printf '%s\t%s\tno report\t\n' "$MODEL" "$API"
done)

count() { awk -F '\t' -v state="$1" '$3 == state' <<< "$RESULTS" | wc -l | tr -d ' '; }
TOTAL=$(wc -l <<< "$RESULTS" | tr -d ' ')
FAILED=$(count "failed")

{
    echo "### 16 KB device tests ($LIST): $(count "passed") of $TOTAL devices passed"
    echo
    echo "Failed: $FAILED. No result, such as a phone that stayed busy: $(count "no result")." \
        "Job cut short: $(count "no report")."
    echo
    echo "What the devices that passed logged:"
    echo
    awk -F '\t' '$3 == "passed" { print ($4 == "" ? "nothing" : $4) }' <<< "$RESULTS" | sort | uniq -c \
        | sed -E 's/^ *([0-9]+) (.*)$/- \2 (on \1)/'
    echo
    echo "| Device | API | Result | Logged |"
    echo "| --- | --- | --- | --- |"
    awk -F '\t' '$3 != "passed" { printf "| %s | %s | %s | %s |\n", $1, $2, $3, $4 }' <<< "$RESULTS"
} > summary.md

STYLE="success"
[ "$(count "passed")" = "$TOTAL" ] || STYLE="warning"
[ "$FAILED" = "0" ] || STYLE="error"
buildkite-agent annotate --style "$STYLE" --context "device-tests-$LIST" < summary.md

[ "$FAILED" = "0" ]
