# 03-users: Sonnet, 2026-12-11

Runner: Claude Sonnet 5.5 (Claude Code, Playwright browser tools, no screenshots). Plan at `1e9801f16`.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| USR-01 | PASS | "User Management" is shown. The list has Owner (owner@example.com), Reader (reader@example.com) and Guest (guest@example.com). |
| USR-02 | PASS | "Create New User" dialog shows "Name is required and must be at least 3 characters." and "Password must be at least 8 characters long.", and Create User is disabled. |
| USR-03 | PASS | The dialog closed and `visitor` (Visitor, visitor@example.com) is in the list. Its Libraries field reads "Books", and it has no Admin badge. Its "Full Administrator Access" checkbox is unticked. |
| USR-04 | MISMATCH | expected: a page "Change Password" with "Update your password to keep your account secure" / seen: heading "Change Password" at /change-password, with the text "Choose your own password to continue. This is needed once, at your first sign-in." |
| USR-05 | PASS | "New password cannot be the same as the current password." |
| USR-06 | MISMATCH | expected: "Password changed successfully!", then the app or the sign-in page / seen: no "Password changed successfully!" text in the snapshot I took right after clicking Update Password. The page was /login, and `[password]` then signed in to /dashboard. |
| USR-07 | PASS | Under "Libraries" the side menu lists "Books"; "Public domain" is not listed. |
| USR-08 | PASS | The address went to /settings?tab=view. There is no "User Management" page, and the only tabs are "View" and "Reader". |
| USR-09 | MISMATCH | expected: `visitor` has no "Download"; `reader` has "Download" / seen: `visitor` has no "Download", but `reader` has none either. The only menu items were "Shelf" and "Streaming Reader", and a search of the page (including the Files tab) found no "Download". |
| USR-10 | PASS | Toast "User visitor deleted successfully". The list now has Owner (owner@example.com), Reader (reader@example.com) and Guest (guest@example.com), which makes three users. |

## Triage

| Case | Result | Verdict | Why | Done |
|---|---|---|---|---|
| USR-04 | MISMATCH | **plan** | The plan expected upstream's subtitle; Tsundoku shows its own: "Choose your own password to continue. This is needed once, at your first sign-in." | Plan fixed. |
| USR-06 | MISMATCH | **bug** | The app logs out the instant the password is changed, so the success text is never seen and the sign-in page says nothing. | hl-67n.120, fixed: the sign-in page now says the password is changed. Plan follows. |
| USR-09 | MISMATCH | **bug** | As in the local run. | hl-67n.121, fixed. |
