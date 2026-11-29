#!/bin/sh
# Browser tests (hl-env.4): Playwright against the Angular dev server, API answered by each spec's
# scenario fixture (frontend/playwright/README.md). Runs in mcr.microsoft.com/playwright, whose
# version must match @playwright/test in frontend/package.json. Same steps by hand:
#   docker run --rm --memory 6g --ipc=host -v <checkout>:/src -w /src <that image> sh ci/browser.sh
# Needs about 6 GB of memory (hl-316).
set -eu
cd "$(dirname "$0")/.."
version=$(node -p "require('./package.json').packageManager.split('@')[1]")
command -v pnpm >/dev/null 2>&1 || npm i -g --silent "pnpm@$version" >/dev/null 2>&1
pnpm install --frozen-lockfile --ignore-scripts >/tmp/install.log 2>&1 || { tail -20 /tmp/install.log; exit 1; }
cd frontend
# what `just e2e-dev` runs; the Playwright image has no just
pnpm exec ng serve --host 127.0.0.1 --port 4301 --configuration development --watch=false >/tmp/serve.log 2>&1 &
i=0
until curl -sf -o /dev/null http://127.0.0.1:4301/; do
  i=$((i + 1))
  [ "$i" -le 120 ] || { echo "The dev server did not start in 10 minutes"; tail -30 /tmp/serve.log; exit 1; }
  sleep 5
done
echo "Dev server up after about $((i * 5))s"
PLAYWRIGHT_PORT=4301 PLAYWRIGHT_START_SERVER=false CI=1 pnpm exec playwright test "$@"
