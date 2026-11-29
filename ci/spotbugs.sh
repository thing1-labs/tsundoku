#!/bin/sh
# Tsundoku: SpotBugs (static analysis for bugs) on the fork's own classes, org.booklore.tsundoku.
# Needs JDK 25; run from anywhere. Any finding fails the job: fix it, or add it to
# ci/spotbugs-exclude.xml with the reason. SPOTBUGS_STRICT=0 only prints.
set -eu
cd "$(dirname "$0")/../backend"
here=$(cd ../ci && pwd)

VERSION=4.10.5
SHA256=cce3244900cc215ccd9f5a8db29ed9468fc47824faf662f4fad005343d96007e
tools=${GRADLE_USER_HOME:-$HOME/.gradle}/tsundoku-tools
home=$tools/spotbugs-$VERSION
if [ ! -f "$home/lib/spotbugs.jar" ]; then
  mkdir -p "$tools"
  tgz=$tools/spotbugs-$VERSION.tgz
  wget -q -O "$tgz" "https://github.com/spotbugs/spotbugs/releases/download/$VERSION/spotbugs-$VERSION.tgz"
  echo "$SHA256  $tgz" | sha256sum -c - >/dev/null || { echo "SpotBugs download: wrong checksum"; rm -f "$tgz"; exit 1; }
  tar -xzf "$tgz" -C "$tools" && rm -f "$tgz"
fi

cp=$(sh "$here/gradlew-locked.sh" -q --console=plain -I "$here/print-classpath.init.gradle" tsundokuRuntimeClasspath | sed -n 's/^TSUNDOKU_CLASSPATH=//p')
[ -n "$cp" ] || { echo "Could not read the runtime classpath"; exit 1; }
[ -d build/classes/java/main/org/booklore/tsundoku ] || { echo "The fork's classes were not compiled"; exit 1; }

out=build/spotbugs-tsundoku.txt
rc=0
java -jar "$home/lib/spotbugs.jar" -textui -effort:max -medium -longBugCodes \
  -onlyAnalyze 'org.booklore.tsundoku.-' -exclude "$here/spotbugs-exclude.xml" \
  -auxclasspath "$cp" -output "$out" build/classes/java/main || rc=$?
[ "$rc" -eq 0 ] || { echo "SpotBugs itself failed (exit $rc)"; exit "$rc"; }

n=$(grep -c . "$out" || true)
echo "SpotBugs: $n finding(s) in the fork's code"
cat "$out"
if [ "${SPOTBUGS_STRICT:-1}" = 1 ] && [ "$n" -gt 0 ]; then exit 1; fi
