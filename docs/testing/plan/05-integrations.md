# Section 5: integrations

Start state: **base**. Sign in as `owner` first. Cases build on each other in order.

### GAL-01 · No integration is added yet
Start: base · Account: owner · Source: code (tsundoku.gallery.*), seen (round 4 part 3)
1. Open **Settings**, then the **Integrations** tab.
Expect: "Integrations gallery", "No integrations added yet." and a button "Browse the gallery".

### GAL-02 · Public Domain is not in the menu before it is set up
Start: as left · Account: owner · Source: rule (hl-67n.106.1.12)
1. Look at the side menu.
Expect: no "Public Domain" item.

### GAL-03 · The gallery lists the official integrations
Start: as left · Account: owner · Source: seen (round 4 part 3)
1. Click **Browse the gallery**.
Expect: "Public domain audiobooks", "Public domain ebooks" and "Tsumu", each with an "Add" button, and the line
"Showing the list that came with this version of Tsundoku."

### GAL-04 · Adding shows what the integration may do, first
Start: as left · Account: owner · Source: code (tsundoku.gallery.contacts, permissions, checksum)
1. Click **Add** on "Public domain ebooks". Scroll down if nothing seems to change.
Expect: a confirmation listing "Contacts", "Permissions" and "SHA-256", with "Add" and "Cancel" buttons.

### GAL-05 · The integration is added
Start: the confirmation from GAL-04 · Account: owner · Source: code (tsundoku.gallery.toast.added*)
1. Click **Add** in the confirmation.
Expect: "Added" with "Public domain ebooks is added. Its settings are under Integrations.", and a row "Public
domain ebooks" above the gallery.

### GAL-06 · Its settings are checked
Start: as left · Account: owner · Source: code (tsundoku.gallery.problem.*), seen (round 4 part 3)
1. Open the **Public domain ebooks** row.
2. In **Books a day, at most**, type `0`.
3. Then type `101` instead.
Expect: "Too small." after step 2 and "Too large." after step 3, and **Save** not clickable while either shows.

### GAL-07 · Valid settings are saved and kept
Start: as left · Account: owner · Source: code (tsundoku.gallery.toast.savedDetail)
1. Set **Books a day, at most** to `5`.
2. In **Library**, choose **Public domain**.
3. Click **Save**.
4. Reload the page and open the row again.
Expect: "The settings are saved." after step 3; after the reload, the library is still Public domain and the
limit 5.

### GAL-08 · Public Domain is in the menu once set up
Start: as left · Account: owner · Source: rule (hl-67n.106.1.12)
1. Reload the page and look at the side menu.
Expect: a "Public Domain" item.

### GAL-09 · Switched off, it leaves the menu
Start: as left · Account: owner · Source: code (tsundoku.gallery.off), rule (hl-67n.106.1.12)
1. In the Public domain ebooks row, untick **Switched on** (save if asked).
2. Reload the page.
Expect: the row shows "Off", and there is no "Public Domain" item in the side menu.

### GAL-10 · Removing asks first, then removes
Start: as left · Account: owner · Source: code (tsundoku.gallery.remove*), seen (round 4 part 3)
1. In the row, click **Remove**.
2. Click **Remove now**.
Expect: after step 1, "Remove now" and "Cancel"; after step 2, the row is gone and "No integrations added yet." shows.
Check: no installed integration.

### GAL-11 · A manual token is shown once
Start: as left · Account: owner · Source: code (tsundoku.integrations.*)
1. Under **Manual tokens**, type `Test tool` in the name box and click **Create token**.
Expect: "Token for Test tool." with "Copy it now: it is shown only once. Tsundoku keeps only a fingerprint of it."
Do not copy the token into your notes.

### GAL-12 · A token is revoked
Start: as left · Account: owner · Source: code (tsundoku.integrations.revoke*)
1. Click **Done**.
2. On the "Test tool" row, click **Revoke**, then **Revoke now**.
Expect: the row shows "Revoked" followed by a date.

### GAL-13 · Users without admin rights have no Integrations tab
Start: as left · Account: reader · Source: seen (round 4 part 3)
1. Log out. Sign in as `reader` and open **Settings**.
2. Open http://tsundoku-fresh:6060/settings?tab=integrations.
Expect: no "Integrations" tab after step 1, and no "Integrations gallery" after step 2.
