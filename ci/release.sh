#!/bin/sh
# The changelog (hl-env.4): one Forgejo release per image version, listing the pull requests
# whose merge commits are in this image and not in the previous release's. Chosen by git history,
# not by time: a pull request merged while this image was building belongs to the next one.
# Runs after the image job on main; also by hand (DRY_RUN=1 prints the notes instead).
#
# The pull requests come from the merge commits Forgejo writes ("Merge pull request '<title>'
# (#<n>) from <branch> into main"), read with git: the job's own token may not read pull
# requests or compare commits (HTTP 404 "Can't read pulls", hl-67n.50), and from 11-21 to 11-29
# that left every release saying "no pull requests". Needs a checkout with history.
#
# Needs: VERSION (the image version, e.g. 2026.11.21.116), SHA (the commit the image was built
# from), SERVER (http://host:3000), REPO (homelab/tsundoku), TOKEN (may create releases). curl,
# jq, git.
set -eu
api="$SERVER/api/v1/repos/$REPO"
# The answer goes into a variable before jq reads it: in a pipe a refused call was lost (sh has
# no pipefail). A call that fails fails the job, with the status and the start of the answer.
get() {
  out=$(mktemp)
  code=$(curl -sS -o "$out" -w '%{http_code}' -H "Authorization: token $TOKEN" "$api/$1") || code=000
  if [ "$code" != 200 ]; then
    echo "GET $1: HTTP $code: $(head -c 300 "$out")" >&2
    rm -f "$out"
    return 1
  fi
  cat "$out"
  rm -f "$out"
}

releases=$(get "releases?limit=10")
prev=$(printf '%s' "$releases" | jq -r --arg v "$VERSION" '[.[] | select(.tag_name != $v)][0].target_commitish // ""')
git cat-file -e "$SHA^{commit}" || { echo "release: $SHA is not in this checkout's history" >&2; exit 1; }
if [ -n "$prev" ] && ! git cat-file -e "$prev^{commit}" 2>/dev/null; then
  echo "release: the previous release's commit $prev is not in this checkout's history" >&2
  exit 1
fi

# newest first; a first release (no previous one) lists everything merged so far
body=$(git log --first-parent --merges --format=%s ${prev:+"$prev.."}"$SHA" \
  | sed -nE "s/^Merge pull request '(.*)' \(#([0-9]+)\) from .* into .*$/- \1 (#\2)/p")
echo "Previous release at ${prev:-none}; pull requests in this release: $(printf '%s' "$body" | grep -c . || true)" >&2
[ -n "$body" ] || body="- No pull requests merged since the previous release (a rebuild of main)."
if [ -n "$prev" ]; then
  body=$(printf 'Merged since the previous release:\n\n%s\n' "$body")
else
  body=$(printf 'Everything merged into the fork so far:\n\n%s\n' "$body")
fi
# shellcheck disable=SC2016  # the backticks are Markdown, not a command
body=$(printf '%s\n\nImage: `%s`\n' "$body" "${IMAGE:-${TSUNDOKU_IMAGE:?set IMAGE or TSUNDOKU_IMAGE}}:$VERSION")

if [ "${DRY_RUN:-}" = 1 ]; then
  printf '%s\n' "$body"
  exit 0
fi
jq -n --arg v "$VERSION" --arg sha "$SHA" --arg body "$body" \
  '{tag_name: $v, target_commitish: $sha, name: $v, body: $body, draft: false, prerelease: false}' |
  curl -fsS -X POST -H "Authorization: token $TOKEN" -H 'Content-Type: application/json' --data @- \
    "$api/releases" | jq -r '"Release \(.tag_name): \(.html_url)"'
