# Tsundoku: notes for whoever works on this code (human or model)

Fork of Grimmory (Java 25, Spring Boot 4, Angular 22, MariaDB). `.github/README.md` says what the fork is
for. This file says how to work on it. Where the maintainers run and ship it is kept with their
own infrastructure notes, not here.

## Where things are
| What | Where |
|---|---|
| Main copy of the code | The maintainers' own Git server; public copies are published from it. |
| Fork backend code | `backend/src/main/java/org/booklore/tsundoku/` (tests under `src/test/.../tsundoku/`) |
| Fork frontend code | `frontend/src/app/features/tsundoku/`, strings under the top-level `"tsundoku"` key in `en.json` |
| Fork database migrations | `classpath:db/tsundoku`, history table `tsundoku_schema_history` (separate from upstream's Flyway history) |
| Pipeline | `.forgejo/workflows/ci.yml` calls `ci/*.sh`; the same scripts run by hand |
| Changelog | Releases of this repo: one per image version, made by the pipeline's release job (`ci/release.sh`) |
| Integration API for acquisition tools | `backend/.../tsundoku/integration/`, documented in `docs/integration-api.md` |
| Fix kept for upstream | `upstream/pdfium4j/` |

## Change flow
1. Branch from `main`: `feature/…`, `fix/…`, `hardening/…` or `chore/…`.
2. Commit messages start with the ticket: `hl-67n.13: add series progress to the card`.
3. Push to `origin`. The pipeline runs on every push.
4. Open a pull request to `main`; fill in the template. `main` only accepts pull requests with
   green checks.

## Build and test
- Builds and test suites need about 6 GB of memory: push and let the pipeline run, or run them
  in a container with `--memory 6g` on a machine that has it.
- Backend tests: `sh ci/backend.sh <gradle args>` in the Gradle image, as the pipeline does.
- Frontend tests: `docker run --rm --memory 6g -v <checkout>:/w -w /w node:26-alpine sh ci/frontend.sh`.
- Browser tests (Playwright, API mocked per spec, see `frontend/playwright/README.md`): the CI job
  `browser` runs `ci/browser.sh` in `mcr.microsoft.com/playwright`. By hand:
  `docker run --rm --memory 6g --ipc=host -v <checkout>:/src -w /src mcr.microsoft.com/playwright:v<version>-noble sh ci/browser.sh [spec]`.
- **Before restarting a Tsundoku container, check for a running library scan**
  (`docker logs --tail 300 <container> | grep library-scan`). A restart kills a scan silently.
- Install kit for other machines: `deploy/tsundoku/` (`tsundoku.sh install | upgrade | backup | uninstall`).

## Code rules
- **Stay out of upstream files where possible.** Fork code lives in the fork packages above. Each
  upstream file we must change gets a comment at the change starting `TSUNDOKU:` that says why,
  so the next upstream merge shows what to keep.
- **Comments say why, not what.** Name the constraint, the bug or the upstream behaviour that
  forced the code. No comments that repeat the line below them.
- **Errors:** fork endpoints answer through `CatalogErrorAdvice` (one error shape). Do not catch
  and ignore; log with context and rethrow or return a reason the UI can show. Never log keys,
  tokens or a user's reading data.
- **Outbound calls:** every call to Hardcover or another provider goes through the shared limiter
  (`HardcoverLimits`) with a timeout, and never while holding a database transaction (the pool
  has 10 connections since upstream #3309, shared with background jobs).
- **Permissions:** every new endpoint is added to `TsundokuEndpointSecurityTest` with its
  expected result for each kind of caller. Library data is checked with `@CheckLibraryAccess`.
- **Database:** a migration is never edited after it has run on dev. Writes need a transaction
  (the pool's auto-commit is off; a write without one is silently lost).
- **Tests come with the change.** Pure logic gets unit tests, anything with SQL gets a test in
  `TsundokuMariaDbTest` style against a real MariaDB.

## Traps already paid for
- A Spring bean with two constructors needs `@Autowired` on one; unit tests do not catch it.
- Two Gradle jobs at once cannot share the `ci-gradle-cache` volume. Run Gradle through `ci/gradlew-locked.sh`, which waits for the cache (hl-xrf.1). The workflow concurrency group is not enough: a run ends when its first job fails, while the others still run.
- gitleaks prints findings only with `-v`, and scans nothing (and passes) if `--log-opts` ends in a space.
- Hardcover's API does not permit `_ilike`.
- Frontend lint (oxlint + eslint + stylelint): `inject()` fields first, `@default never;` in
  `@switch`, `!==` in templates, `<label for>` plus `inputId` on `p-checkbox`, `@media (width <= N)`.
- Development and production instances use separate Hardcover keys; never test with production's.
- Metadata writes: `REPLACE_ALL` empties every field the request leaves out. For a targeted edit
  use `REPLACE_WHEN_PROVIDED` plus `clearFlags` for the fields to empty, and read and save the
  whole record first (hl-zu8).
- Cover quality is judged by pixel dimensions (look at both if they are close), never by file
  size: a smaller file can be the better image. Before restoring a cover from a backup, check
  that the backup is actually better (hl-1gp).
- Upstream merges: `.github/dependabot.yml` and upstream's `.github/workflows/*` and `.github/actions/` were deleted here
  on purpose (their release and notification jobs must not run in our repository), as were
  their issue and discussion templates, `FUNDING.yml` and `cliff.toml` (they point at
  upstream's Discord, sponsors and changelog); resolve with `git rm`. The same goes for
  upstream's root `README.md`, `GOVERNANCE.md`, `crowdin.yml`, `.coderabbit.yaml`, `unraid.xml`,
  `scripts/release/`, `docs/MAKING-A-RELEASE.md` and `deploy/{compose,helm,podman}/` (their
  branding, contacts and release channels). Keep ours on conflict in `CONTRIBUTING.md`,
  `SECURITY.md`, `AI_POLICY.md`, the Code of Conduct contact, the guides in `docs/` and the
  `DEVELOPMENT.md` files (renamed to Tsundoku), and the logo files: `assets/`, the icons in
  `frontend/public/` and `frontend/src/assets/`, and the inline logos marked `TSUNDOKU: temporary`
  (hl-67n.46). Our GitHub workflow is `.github/workflows/tsundoku.yml`.
