# Section 3: users and what they may do

Start state: **base**. Cases build on each other in order. The password `visitor-pass-1` and `visitor-pass-2`
below are throwaway values for a user this section creates and deletes; they are not secrets.

### USR-01 · The admin sees every user
Start: base · Account: owner · Source: code (settingsUsers.*)
1. Sign in as `owner`.
2. Open **Settings**, then the **Users** tab.
Expect: "User Management", with `owner`, `reader` and `guest` in the list.

### USR-02 · A new user's name and password are checked
Start: as left · Account: owner · Source: code (settingsUsers.createDialog.*)
1. Click **Add User**.
2. Type `ab` in **Full Name**, then click in **Username**.
3. Type `abc` in **Password**, then click in **Confirm Password**.
Expect: a dialog "Create New User" showing "Name is required and must be at least 3 characters." and "Password
must be at least 8 characters long.", and **Create User** not clickable.

### USR-03 · A new user is created
Start: the dialog from USR-02 · Account: owner · Source: code (settingsUsers.createDialog.*)
1. Full Name `Visitor`, Username `visitor`, Email `visitor@example.com`.
2. Password and Confirm Password: `visitor-pass-1`.
3. In **Accessible Libraries**, tick **Books** only, then press Escape.
4. Click **Create User**.
Expect: the dialog closes and `visitor` is in the user list.
Check: `visitor` exists, is not an admin, and has the library Books only.

### USR-04 · A new user must change the password first
Start: as left · Account: visitor · Source: rule (forced first sign-in password change), code (tsundoku-translations: shared.changePassword.subtitle)
1. Log out. Sign in as `visitor` with `visitor-pass-1`.
Expect: a page "Change Password" with "Choose your own password to continue. This is needed once, at your first
sign-in.", before the app opens.

### USR-05 · The new password must differ from the old one
Start: as left · Account: visitor · Source: code (shared.changePassword.validation.sameAsCurrentPassword)
1. Current Password `visitor-pass-1`; New Password and Confirm New Password `visitor-pass-1`.
2. Click **Update Password**.
Expect: "New password cannot be the same as the current password."

### USR-06 · The password is changed
Start: as left · Account: visitor · Source: code (tsundoku.login.passwordChanged; hl-67n.120)
1. Change New Password and Confirm New Password to `visitor-pass-2`.
2. Click **Update Password**.
Expect: the sign-in page with "Your password is changed. Sign in with the new one.", where `visitor-pass-2` works.

### USR-07 · A user sees only the libraries given to them
Start: signed in as visitor · Account: visitor · Source: rule (selectedLibraries)
1. Look at the side menu under "Libraries".
Expect: "Books" is listed and "Public domain" is not.

### USR-08 · A user without admin rights cannot open user management
Start: as left · Account: visitor · Source: seen (round 4 part 3: an admin tab by address goes to the View tab)
1. Open http://tsundoku-fresh:6060/settings?tab=users.
Expect: no "User Management" page; the Settings page shows only tabs for this user's own preferences.

### USR-09 · Download is offered only to users who may download
Start: as left · Account: visitor, then reader · Source: rule (permissionDownload)
1. Search for `Pride and Prejudice` (the search box at the top) and open the book.
2. Look for **Download** on the book's page and in its menu ("…").
3. Log out, sign in as `reader`, and repeat steps 1 and 2.
Expect: `visitor` has no "Download"; `reader` has "Download".

### USR-10 · A user is deleted
Start: as left · Account: owner · Source: code (settingsUsers.actions.deleteUser)
1. Log out, sign in as `owner`, open **Settings** → **Users**.
2. On `visitor`'s row, click **Delete user** and confirm.
Expect: `visitor` is gone from the list; `owner`, `reader` and `guest` remain.
Check: three users.
