#!/bin/sh
# Tsundoku: build the image and push it to Forgejo's registry (hl-env.4).
# Runs in the pipeline's image job: buildctl sends the build to the BuildKit daemon on the runner
# host. Tags: <yyyy.mm.dd>.<run number> (the version), sha-<short sha>, and main.
# Needs BUILDKIT_HOST (default tcp://172.17.0.1:1234), IMAGE (or TSUNDOKU_IMAGE, which the CI
# runner's config provides, so no address lives in this repo), SHA, RUN_NUMBER, and for
# the push REGISTRY_AUTH: a Docker config.json with a login that may write packages (ci-bot's,
# mounted from the runner; Forgejo's registry refuses the job's own token). Without it the job
# builds and does not push.
set -eu
: "${BUILDKIT_HOST:=tcp://172.17.0.1:1234}"
export BUILDKIT_HOST
# US Eastern written out: the job image has no time zone data, so a zone name would mean UTC.
# VERSION is given when the version already exists: the public repo builds a release tag.
version=${VERSION:-"$(TZ=EST5EDT,M3.2.0,M11.1.0 date +%Y.%m.%d).$RUN_NUMBER"}
# The moving tag: "main" for the internal pipeline's builds, "latest" for public releases.
channel=${CHANNEL_TAG:-main}
short=$(printf '%s' "$SHA" | cut -c1-9)

push=false
if [ -r "${REGISTRY_AUTH:-/nonexistent}" ]; then
  push=true
  # buildctl reads the login from DOCKER_CONFIG and hands it to the daemon for this build only
  DOCKER_CONFIG=$(dirname "$REGISTRY_AUTH")
  export DOCKER_CONFIG
else
  echo "No registry login at REGISTRY_AUTH: building only, not pushing"
fi

IMAGE=${IMAGE:-${TSUNDOKU_IMAGE:?set IMAGE, or TSUNDOKU_IMAGE in the CI runner config}}
# The Dockerfile's labels point at upstream Grimmory; ours replace them with the repository the
# build came from, as Actions reports it (hl-67n.42).
SOURCE_URL=${SOURCE_URL:-${GITHUB_SERVER_URL%/}/${GITHUB_REPOSITORY}}
# File links differ: Forgejo uses /src/branch/<b>/<path>, GitHub /blob/<b>/<path>.
case "$SOURCE_URL" in
  https://github.com/*) docs_url="$SOURCE_URL/blob/main/deploy/tsundoku/README.md" ;;
  *) docs_url="$SOURCE_URL/src/branch/main/deploy/tsundoku/README.md" ;;
esac
# Every image is built for amd64 and arm64 (hl-67n.105.7: Raspberry Pi, Apple-silicon and ARM NAS homelabs).
# The build stages run natively and cross-build; only the final stage's few RUN steps use BuildKit's built-in
# emulation. PLATFORMS=linux/amd64 builds one, e.g. to test quickly.
PLATFORMS=${PLATFORMS:-linux/amd64,linux/arm64}
# MAVEN_MIRROR (optional): a mirror of Maven Central for builders that Central rate-limits; see
# ci/maven-mirror.init.gradle. Unset, the build uses Central as before.
mirror_arg=${MAVEN_MIRROR:+build-arg:MAVEN_MIRROR=$MAVEN_MIRROR}
echo "Building $IMAGE:$version (sha-$short) for $PLATFORMS${MAVEN_MIRROR:+ via mirror $MAVEN_MIRROR}"
buildctl build --progress=plain \
  --frontend dockerfile.v0 --local context=. --local dockerfile=. \
  --opt platform="$PLATFORMS" \
  --opt build-arg:APP_VERSION="$version" --opt build-arg:APP_REVISION="$SHA" \
  --opt label:org.opencontainers.image.title=Tsundoku \
  --opt label:org.opencontainers.image.description="Tsundoku: a self-hosted ebook and audiobook library (a fork of Grimmory)" \
  --opt label:org.opencontainers.image.source="$SOURCE_URL" \
  --opt label:org.opencontainers.image.url="$SOURCE_URL" \
  --opt label:org.opencontainers.image.documentation="$docs_url" \
  ${mirror_arg:+--opt "$mirror_arg"} \
  --output "type=image,\"name=$IMAGE:$version,$IMAGE:sha-$short,$IMAGE:$channel\",push=$push"
if [ "$push" = true ]; then echo "Pushed $IMAGE:$version"; else echo "Built $IMAGE:$version (not pushed)"; fi
# for the release job (the changelog)
[ -z "${GITHUB_OUTPUT:-}" ] || echo "version=$version" >> "$GITHUB_OUTPUT"
