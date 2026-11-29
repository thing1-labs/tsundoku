#!/bin/sh
# Tsundoku: run ./gradlew (from the current directory) holding a lock on the Gradle cache.
# Several jobs share one cache volume (ci-gradle-cache), and Gradle cannot share a cache between
# containers: its "release the lock" request cannot reach a process in another container, so the
# second build fails with "Timeout waiting to lock journal cache" (hl-xrf.1). This makes it wait.
# The workflow's concurrency group is not enough: a run counts as finished as soon as one of its
# jobs fails, while its other jobs are still running.
# No daemon: an idle daemon left behind after this returns would keep holding the cache.
set -eu
lock=${GRADLE_USER_HOME:-$HOME/.gradle}/tsundoku-gradle.lock
mkdir -p "$(dirname "$lock")"
if ! flock -n "$lock" true; then
  echo "Another Gradle job is using the shared cache; waiting for it to finish" >&2
fi
exec flock "$lock" ./gradlew --no-daemon "$@"
