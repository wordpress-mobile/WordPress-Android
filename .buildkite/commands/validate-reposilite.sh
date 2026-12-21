#!/usr/bin/env bash

set -euo pipefail

echo "--- :gradle: Resolve dependencies, bypassing the local cache"
./gradlew help --refresh-dependencies 2>&1 | tee gradle.log

echo "--- :mag: Gradle routed through Reposilite"
if ! grep -q "Routing dependencies through Reposilite" gradle.log; then
  echo "^^^ +++"
  echo "❌ Gradle did not route through Reposilite"
  exit 1
fi
echo "✅ Routed through Reposilite and resolved"
