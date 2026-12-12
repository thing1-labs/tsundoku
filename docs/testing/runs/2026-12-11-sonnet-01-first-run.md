# 01-first-run: Sonnet, 2026-12-11

Runner: Claude Sonnet 5.5 (Claude Code, Playwright browser tools, no screenshots). Plan at `1e9801f16`.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| FR-01 | PASS | "Welcome to Tsundoku", "Setup your initial admin account to get started", and "Create Admin Account" shown as [disabled] |
| FR-02 | PASS | "Username is required" under the Username box |
| FR-03 | PASS | "Valid email is required" under the Email Address box |
| FR-04 | PASS | "Minimum 8 characters required" under the Password box |
| FR-05 | PASS | "Passwords do not match" under Confirm Password, and "Create Admin Account" still [disabled] |
| FR-06 | BLOCKED | I clicked "Create Admin Account" and the page went to /login with "Welcome Back". I never read "Admin account created successfully! Redirecting..." in a snapshot, because the click's snapshot was only saved to a file I could not open. The "Check" (exactly one user, `owner`, an admin) was not done, as no user list was opened. |
| FR-07 | PASS | Opening /setup ended on /login, showing "Welcome Back" and no setup form |
| FR-08 | PASS | "Invalid credentials" in an alert, and the page stayed on /login |
| FR-09 | PASS | Went to /dashboard. The side menu has "Dashboard", "All Books", "Series" and more. |
| FR-10 | PASS | After clicking "Log out" in the Profile dialog, the page went to /login with "Welcome Back" |

## Triage

| Case | Result | Verdict | Why | Done |
|---|---|---|---|---|
| FR-06 | BLOCKED | **runner** | The account was made and the sign-in page came up; the success text was on screen only before the redirect and the runner's snapshot went to a file it could not read. The Check (one user, `owner`, admin) is for triage, not the runner: met. | Runner note: look for a toast right after the click. |
