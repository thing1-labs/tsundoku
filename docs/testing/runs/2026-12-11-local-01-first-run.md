# 01-first-run: local model, 2026-12-11

Runner: local model, Qwen 3.5 9B in LM Studio (Hermes agent, Playwright browser tools). Plan at `1e9801f16`.

Local model (Qwen 9B via Hermes). FR-01's result was written from the session's compacted memory, not a fresh look.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| FR-01 | PASS | "Welcome to Tsundoku" heading, "Setup your initial admin account to get started" paragraph, and disabled "Create Admin Account" button visible |
| FR-02 | PASS | "Username is required" appeared under Username box after clicking without typing |
| FR-03 | PASS | "Valid email is required" appeared under Email Address box after typing invalid email |
| FR-04 | PASS | "Minimum 8 characters required" appeared under Password box after typing short password |
| FR-05 | PASS | "Passwords do not match" appeared under Confirm Password, button disabled |
| FR-06 | PASS | Admin account created, redirected to /login, exactly one user (owner) with Admin role in User Management |
| FR-07 | PASS | No setup form visible; redirected to sign-in page with "Welcome Back" heading |
| FR-08 | PASS | "Invalid credentials" alert displayed, login page remained after Sign In with wrong password |
| FR-09 | PASS | App opened at /dashboard with primary navigation sidebar including "Dashboard" link |
| FR-10 | PASS | Clicking "Log out" redirected to sign-in page with "Welcome Back" heading |

## Triage

Nothing to triage.
