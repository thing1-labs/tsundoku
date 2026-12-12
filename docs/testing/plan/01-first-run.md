# Section 1: first-run setup and signing in

Start state: **empty** for the whole section. Cases build on each other in order. Nobody is signed in at the start.

### FR-01 · A new instance asks for its administrator
Start: empty · Account: none · Source: code (shared.setup.*)
1. Open http://tsundoku-fresh:6060.
Expect: a page headed "Welcome to Tsundoku" with "Setup your initial admin account to get started", and a button
"Create Admin Account" that cannot be clicked yet.

### FR-02 · The username is required
Start: as left by FR-01 · Account: none · Source: code (shared.setup.validation.usernameRequired)
1. Click in the **Username** box. Type nothing.
2. Click in the **Full Name** box.
Expect: "Username is required" under the Username box.

### FR-03 · The e-mail address must be valid
Start: as left · Account: none · Source: code (shared.setup.validation.emailRequired)
1. Type `owner-at-example` in **Email Address**.
2. Click in the **Password** box.
Expect: "Valid email is required" under the Email Address box.

### FR-04 · The password needs eight characters
Start: as left · Account: none · Source: code (shared.setup.validation.passwordMinLength)
1. Type `abc` in **Password**.
2. Click in the **Confirm Password** box.
Expect: "Minimum 8 characters required" under the Password box.

### FR-05 · The two passwords must match
Start: as left · Account: none · Source: code (shared.setup.validation.passwordsMismatch)
1. Clear **Password** and type `owner-test-1`.
2. In **Confirm Password**, type `owner-test-2`.
3. Click in the **Username** box.
Expect: "Passwords do not match" under Confirm Password, and "Create Admin Account" still cannot be clicked.

### FR-06 · Creating the administrator
Start: as left · Account: none · Source: code (shared.setup.successMessage, auth.login.title)
1. Fill in: Username `owner`, Full Name `Owner`, Email Address `owner@example.com`.
2. Clear both password boxes and type the **owner** password from the accounts section in each.
3. Click **Create Admin Account**.
Expect: "Admin account created successfully! Redirecting...", then within a few seconds a sign-in page headed
"Welcome Back".
Check: exactly one user, `owner`, who is an admin.

### FR-07 · The setup page does not come back
Start: as left · Account: none · Source: rule (hl-67n.106.1, round 4 part 1)
1. Open http://tsundoku-fresh:6060/setup in the same tab.
Expect: no "Welcome to Tsundoku" setup form; the sign-in page "Welcome Back" (or the app, if signed in) instead.

### FR-08 · A wrong password is refused
Start: sign-in page · Account: none · Source: code (ApiError.INVALID_CREDENTIALS)
1. Type `owner` in **Username** and `not-the-password` in **Password**.
2. Click **Sign In**.
Expect: "Invalid credentials", and the sign-in page stays.

### FR-09 · Signing in
Start: sign-in page · Account: owner · Source: code (layout.menu.*)
1. Clear the boxes. Type `owner` and the owner password from the accounts section.
2. Click **Sign In**.
Expect: the app opens, with a menu at the side that includes "Dashboard".

### FR-10 · Signing out
Start: signed in as owner · Account: owner · Source: code (layout.menu.logout)
1. Open the account menu (your name or picture, at the top or bottom of the side menu).
2. Click **Log out**.
Expect: the sign-in page "Welcome Back".
