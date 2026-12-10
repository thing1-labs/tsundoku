#!/bin/sh
# Tsundoku: frontend lint and unit tests. Needs Node (the version in dev.docker-compose.yml); run from anywhere.
set -eu
cd "$(dirname "$0")/.."

export PNPM_HOME="${PNPM_HOME:-/pnpm}"
export PATH="$PNPM_HOME/bin:$PATH"
if ! command -v pnpm >/dev/null 2>&1; then
  version=$(node -p "require('./package.json').packageManager.split('@')[1]")
  ENV="$HOME/.shrc" SHELL=/bin/sh npx --yes get-pnpm "$version"
fi

pnpm install --frozen-lockfile --ignore-scripts
cd frontend
node scripts/check-page-scroll.mjs
pnpm run lint
TZ=UTC pnpm run test
