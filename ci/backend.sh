#!/bin/sh
# Tsundoku: backend tests. Needs JDK 25; run from anywhere.
# With TSUNDOKU_TEST_DB_URL (and _USER / _PASSWORD) pointing at a throwaway MariaDB, the MariaDB tests
# run too; without it they are skipped. Extra arguments go to Gradle, e.g.
#   ci/backend.sh --tests 'org.booklore.tsundoku.*'
set -eu
cd "$(dirname "$0")/../backend"

# native libraries some tests load (Alpine images only)
if command -v apk >/dev/null 2>&1 && [ ! -e /usr/lib/libarchive.so ]; then
  apk add --no-cache libstdc++ libgcc libarchive >/dev/null
  ln -sf /usr/lib/libarchive.so.13 /usr/lib/libarchive.so
fi

if [ -n "${TSUNDOKU_TEST_DB_URL:-}" ]; then
  hostport=$(printf '%s' "$TSUNDOKU_TEST_DB_URL" | sed -n 's#^jdbc:mariadb://\([^/?]*\).*#\1#p')
  host=${hostport%%:*}
  port=${hostport##*:}
  [ "$port" = "$hostport" ] && port=3306
  echo "Waiting for the test database at $host:$port"
  i=0
  until nc -z "$host" "$port" 2>/dev/null; do
    i=$((i + 1))
    [ "$i" -gt 120 ] && { echo "The test database did not come up"; exit 1; }
    sleep 1
  done
else
  echo "TSUNDOKU_TEST_DB_URL is not set: the MariaDB tests will be skipped"
fi

rm -rf build/test-results/test build/test-results/databaseTest
rc=0
# databaseTest: upstream's MariaDB tests (tag "database"), only when a database is configured
tasks=test
[ -n "${TSUNDOKU_DATABASE_TEST_URL:-}" ] && tasks="test databaseTest"
# shellcheck disable=SC2086
sh ../ci/gradlew-locked.sh $tasks --continue --console=plain -q "$@" || rc=$?

results=$(ls build/test-results/test/*.xml build/test-results/databaseTest/*.xml 2>/dev/null || true)
if [ -n "$results" ]; then
  # shellcheck disable=SC2086
  cat $results \
    | grep -o 'testsuite name="[^"]*" tests="[0-9]*" skipped="[0-9]*" failures="[0-9]*" errors="[0-9]*"' \
    | awk -F'"' '{t+=$4; s+=$6; f+=$8; e+=$10} END {print "Backend: " t " tests, " f " failures, " e " errors, " s " skipped"}'
  # shellcheck disable=SC2086
  failed=$(grep -l -E '<failure|<error' $results 2>/dev/null || true)
  if [ -n "$failed" ]; then
    echo "Failing tests (first lines of each message):"
    for f in $failed; do
      echo "  $(basename "$f" .xml | sed 's/^TEST-//')"
      grep -A3 -E '<(failure|error) ' "$f" | sed 's/^/      /' | cut -c1-300 | head -20
    done
  fi
fi

# Coverage of the fork's own code, least covered classes first (information only, never fails the job).
csv=build/reports/jacoco/test/jacocoTestReport.csv
if [ -f "$csv" ]; then
  awk -F, '$2 ~ /^org\.booklore\.tsundoku/ {
      lm += $8; lc += $9; bm += $6; bc += $7
      if ($8 + $9 > 3) printf "%3d%% %4d/%-4d %s.%s\n", 100 * $9 / ($8 + $9), $9, $8 + $9, substr($2, 14), $3 > "/tmp/tsundoku-coverage.txt"
    }
    END {
      if (lm + lc > 0) printf "Fork coverage: %d%% of lines (%d of %d), %d%% of branches\n", 100 * lc / (lm + lc), lc, lm + lc, (bm + bc > 0 ? 100 * bc / (bm + bc) : 100)
    }' "$csv"
  if [ -f /tmp/tsundoku-coverage.txt ]; then
    echo "Least covered fork classes (lines covered/total):"
    sort -n /tmp/tsundoku-coverage.txt | head -25
    rm -f /tmp/tsundoku-coverage.txt
  fi
fi
exit "$rc"
