# 02-libraries: local model, 2026-12-11

Runner: local model, Qwen 3.5 9B in LM Studio (Hermes agent, Playwright browser tools). Plan at `1e9801f16`.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| LIB-01 | PASS | "Books" and "Public domain" listed under Libraries section |
| LIB-02 | PASS | 122 books shown for Books (in side menu beside name) |
| LIB-03 | PASS | Dialog shows "New Library", paragraph "Configure your book collection", textbox with placeholder "Enter library name", Create button not clickable |
| LIB-04 | MISMATCH | expected: "Library Name Exists" with "This library name is already taken." / seen: empty alertdialog wrapper at ref=f1e2, no error text visible |
| LIB-05 | MISMATCH | expected: message containing "is already in the library 'Books'" / seen: empty alertdialog wrapper at ref=f1e2, no error text visible |
| LIB-06 | PASS | Page title shows "Inbox - Tsundoku", side menu shows Inbox with 0 books |
| LIB-07 | PASS | "Inbox" gone from side menu, "Books" and "Public domain" remain, Books has 122 books |

## Triage

| Case | Result | Verdict | Why | Done |
|---|---|---|---|---|
| LIB-04 | MISMATCH | **runner** | The runner read the dialog before its text rendered. Sonnet read "This library name is already taken." in the same case. | Runner note on toasts and dialogs. |
| LIB-05 | MISMATCH | **runner** | As LIB-04: Sonnet read the expected message. | As LIB-04. |
