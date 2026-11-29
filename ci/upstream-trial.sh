#!/bin/sh
# Nightly trial merge of upstream (hl-env.4): merges Grimmory's develop into our main in the
# job's own checkout, so a conflict or a broken build shows up the day upstream causes it, not
# at the next real merge. Nothing is pushed anywhere.
#
# Run from a checkout of our main with full history. Prints what upstream changed, which of those
# files the fork also changed (the ones that hurt at merge time), and the conflicts if any.
# Exit 0: merged cleanly (the working tree is left merged, for the build steps that follow).
# Exit 1: conflicts.
set -eu
UPSTREAM_URL=${UPSTREAM_URL:-https://github.com/grimmory-tools/grimmory.git}
UPSTREAM_BRANCH=${UPSTREAM_BRANCH:-develop}

git fetch -q "$UPSTREAM_URL" "$UPSTREAM_BRANCH"
upstream=$(git rev-parse FETCH_HEAD)
base=$(git merge-base HEAD "$upstream")

echo "Upstream $UPSTREAM_BRANCH: $(git log -1 --format='%h %cs %s' "$upstream")"
echo "Last shared commit: $(git log -1 --format='%h %cs %s' "$base")"
echo "Upstream commits not merged yet: $(git rev-list --count "$base..$upstream")"
if [ "$base" = "$upstream" ]; then
  echo "Nothing new upstream."
  exit 0
fi

both=$(mktemp)
git diff --name-only "$base" "$upstream" | sort > "$both.up"
git diff --name-only "$base" HEAD | sort > "$both.ours"
comm -12 "$both.up" "$both.ours" > "$both"
echo
echo "Files changed upstream that the fork changed too ($(wc -l < "$both")):"
sed 's/^/  /' "$both"
rm -f "$both" "$both.up" "$both.ours"

echo
if git -c user.name=tsundoku-ci -c user.email=ci@tsundoku.invalid merge --no-edit -q "$upstream" >/dev/null 2>&1; then
  echo "Merged cleanly. The build and tests that follow run on the merged code."
  exit 0
fi
echo "CONFLICTS (resolve these at the next upstream merge):"
git diff --name-only --diff-filter=U | sed 's/^/  /'
git merge --abort
exit 1
