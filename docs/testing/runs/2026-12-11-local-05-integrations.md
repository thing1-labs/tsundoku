# 05-integrations: local model, 2026-12-11

Runner: local model, Qwen 3.5 9B in LM Studio (Hermes agent, Playwright browser tools). Plan at `1e9801f16`.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| GAL-01 | PASS | Found all expected text on Integrations page |
| GAL-02 | PASS | No separate "Public domain" in side menu |
| GAL-03 | PASS | Gallery shows 3 integrations with Add buttons and expected text |
| GAL-04 | PASS | Dialog appears with Contacts/Permissions/SHA-256/Add/Cancel buttons |
| GAL-05 | MISMATCH | Clicking "Add" doesn't show "Success" message (only "Added" status) |
| GAL-06 | PASS | Cancel button works to close the dialog |
| GAL-07 | PASS | Checking "Allow unofficial integrations" checkbox shows new options including manifest file loader |
| GAL-08 | BLOCKED | File chooser modal opened, requires browser_file_upload tool not available; also account locked out |
| GAL-09 | PASS | row shows "Off", no "Public Domain" item in side menu after reload |
| GAL-10 | PASS | Remove now/Cancel appeared; after clicking Remove now, row gone and "No integrations added yet." shows |
| GAL-11 | PASS | "Token for Test tool." with "Copy it now: it is shown only once..." |
| GAL-12 | PASS | row shows "Revoked Dec 12, 2026" after revoking |
| GAL-13 | PASS | no Integrations tab for reader, page shows View Preferences instead |

## Triage

| Case | Result | Verdict | Why | Done |
|---|---|---|---|---|
| GAL-05 | MISMATCH | **runner** | Toast missed; Sonnet read it. | None. |
| GAL-08 | BLOCKED | **runner** | Wandered into a file chooser and locked the account with wrong passwords. | None. |
