# 05-integrations: Sonnet, 2026-12-11

Runner: Claude Sonnet 5.5 (Claude Code, Playwright browser tools, no screenshots). Plan at `d6ff07696`.

Rerun with the fixed runner notes.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| GAL-01 | PASS | "Integrations gallery", "No integrations added yet.", button "Browse the gallery" |
| GAL-02 | PASS | No "Public Domain" item in the side menu. A library named "Public domain" is listed under Libraries. |
| GAL-03 | PASS | "Public domain audiobooks", "Public domain ebooks" and "Tsumu", each with an Add button, and "Showing the list that came with this version of Tsundoku." |
| GAL-04 | PASS | Dialog "Public domain ebooks" listing Contacts, Permissions and SHA-256, with "Add" and "Cancel" buttons |
| GAL-05 | PASS | "Added" with "Public domain ebooks is added. Its settings are under Integrations."; a row "Public domain ebooks" above the gallery |
| GAL-06 | PASS | "Too small." after `0` and "Too large." after `101`; Save was disabled in both states |
| GAL-07 | PASS | "The settings are saved." after Save. After the reload, Library was "Public domain" and Books a day was 5. |
| GAL-08 | PASS | The side menu has a "Public Domain" link (/public-domain) |
| GAL-09 | PASS | The row reads "1.1.0 · Source · Off" after the reload, and the side menu has no "Public Domain" item. Save was not asked for. I clicked Save anyway before the reload. |
| GAL-10 | PASS | After Remove: "Remove now" and "Cancel". After Remove now: the row is gone and "No integrations added yet." shows. The Check ("no installed integration") is met on screen: the gallery list is empty. |
| GAL-11 | PASS | "Token for Test tool." with "Copy it now: it is shown only once. Tsundoku keeps only a fingerprint of it." |
| GAL-12 | PASS | The "Test tool" row shows "Revoked Dec 12, 2026" |
| GAL-13 | PASS | As reader, Settings has only the "View" and "Reader" tabs. Opening /settings?tab=integrations redirected to /settings?tab=view, with no "Integrations gallery" or "Manual tokens". |

## Triage

Nothing to triage.
