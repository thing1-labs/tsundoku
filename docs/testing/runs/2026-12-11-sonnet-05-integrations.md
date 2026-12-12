# 05-integrations: Sonnet, 2026-12-11

Runner: Claude Sonnet 5.5 (Claude Code, Playwright browser tools, no screenshots). Plan at `1e9801f16`.

This run started while the instance was still scanning Books (the count went 35, 58, 122). The fixture now waits for the first scan.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| GAL-01 | NO RESULT |  |
| GAL-02 | NO RESULT |  |
| GAL-03 | NO RESULT |  |
| GAL-04 | NO RESULT |  |
| GAL-05 | NO RESULT |  |
| GAL-06 | NO RESULT |  |
| GAL-07 | NO RESULT |  |
| GAL-08 | NO RESULT |  |
| GAL-09 | PASS | The row shows "Off" and there is no "Public Domain" item in the side menu. I left the box unticked, clicked Save, then reloaded. |
| GAL-10 | PASS | After step 1 the row showed "Remove now" and "Cancel". After step 2 the row was gone and "No integrations added yet." showed. The side menu has no "Public Domain" item. |
| GAL-11 | PASS | "Token for Test tool." with "Copy it now: it is shown only once. Tsundoku keeps only a fingerprint of it." |
| GAL-12 | PASS | The "Test tool" row shows "Revoked Dec 12, 2026". |
| GAL-13 | PASS | As `reader`, Settings has only the "View" and "Reader" tabs. The integrations URL redirected to /settings?tab=view, and "Integrations gallery" does not show. |

## Triage

| Case | Result | Verdict | Why | Done |
|---|---|---|---|---|
| GAL-01..08 | NO RESULT | **runner** | Done (its messages say so) but left out of the final answer. | Runner note: every case gets a line in the final answer. Section rerun below. |
