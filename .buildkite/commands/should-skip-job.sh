#!/bin/bash -eu

# Usage: should-skip-job.sh [validation|locale-consistency|gradle|build|library-lint] [verified-push-base]
# Prints a skip reason, or false to run. Both exit 0; invalid arguments exit 15.
# shared-pipeline-vars uses this output for pipeline skip values before jobs get an agent.
# Webhook PRs and verified trunk push ranges can skip. WORDPRESS_CI_FULL_BUILD=1 forces a full run.

run_job() { echo false; exit 0; }

job="${1:-}"
case "$job" in
  validation|locale-consistency|gradle|build|library-lint) ;;
  *) echo "Unknown job type: $job" >&2; exit 15 ;;
esac

if [[ ${WORDPRESS_CI_FULL_BUILD:-} == 1 || -n ${BUILDKITE_TAG:-} || ${PIPELINE:-pipeline.yml} != pipeline.yml ]]; then
  run_job
fi
if [[ ${BUILDKITE_SOURCE:-} == webhook && ${BUILDKITE_PULL_REQUEST:-} =~ ^[0-9]+$ ]]; then
  changed_files=(pr_changed_files)
elif [[ -n ${2:-} ]]; then
  changed_files=(check_changed_files --base "$2")
else
  run_job
fi

# Limit text-file exclusions to store metadata. FluxC generates code from endpoint .txt files.
PATTERNS=(
  'README.md' 'CONTRIBUTING.md' 'CODE-OF-CONDUCT.md' 'SECURITY.md' 'AGENTS.md' 'CLAUDE.md'
  'docs/*' '.github/*.md' '.claude/skills/*.md' '.github/dependabot.yml' '.gitignore'
  'LICENSE.md' 'WordPress/metadata/PlayStoreStrings.po' 'WordPress/jetpack_metadata/PlayStoreStrings.po'
  'WordPress/metadata/*.txt' 'WordPress/jetpack_metadata/*.txt'
  'fastlane/metadata/*' 'fastlane/jetpack_metadata/*'
)
case "$job" in
  # Locale Consistency compares Gradle and Fastlane declarations. It doesn't read translations.
  # Limit this to localized resources. Default and API-specific strings can affect tests.
  validation|locale-consistency)
    PATTERNS+=(
      'WordPress/src/*/res/values-[a-z][a-z]/strings.xml'
      'WordPress/src/*/res/values-[a-z][a-z]-r[A-Z][A-Z]/strings.xml'
      'WordPress/src/main/res/values-kmr/strings.xml'
    )
    ;;
esac

# Locale consistency and prototypes invoke Fastlane. The other jobs only use Gradle.
case "$job" in
  gradle|library-lint|validation) PATTERNS+=('fastlane/*' 'Gemfile' 'Gemfile.lock') ;;
esac
if [[ "$job" == library-lint ]]; then
  PATTERNS+=('WordPress/src/*' 'WordPress/metadata/*' 'WordPress/jetpack_metadata/*')
fi

# Empty diffs, unknown paths and errors keep the job.
"${changed_files[@]}" --all-match "${PATTERNS[@]}" >&2 || run_job
echo "No relevant files changed"
