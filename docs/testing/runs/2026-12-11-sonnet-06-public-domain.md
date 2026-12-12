# 06-public-domain: Sonnet, 2026-12-11

Runner: Claude Sonnet 5.5 (Claude Code, Playwright browser tools, no screenshots). Plan at `d6ff07696`.

## Result lines

| Case | Result | What the runner wrote |
|---|---|---|
| PD-01 | PASS | heading "Public Domain"; sources "Project Gutenberg" and "Wikisource" (no Standard Ebooks); "Project Gutenberg: 78518 books, list from Dec 12, 2026." |
| PD-02 | PASS | "Alice's Adventures in Wonderland" / "Lewis Carroll · released 2008 · en" is result 9 of the list |
| PD-03 | PASS | "Frankenstein; or, The modern Prometheus" / "Mary Wollstonecraft Shelley · released 1993 · en" |
| PD-04 | PASS | "Nothing found. Try part of the title or the author's last name." |
| PD-05 | PASS | toast "On its way" / "Alice's Adventures in Wonderland will be in the library shortly."; after waiting, the "Books added recently" row reads "In the library" "Alice's Adventures in Wonderland" |
| PD-06 | BLOCKED | Step 3: the book is in the Public domain library (/book/123) and Read opened /ebook-reader/book/123, but the snapshot showed no reader text (only a hidden chapter title "Alice's Adventures in Wonderland"), and there is no screenshot tool, so I could not see the text. |
| PD-07 | PASS | before: "Type a title or an author to search Wikisource."; after: "The Raven Days", "The Raven and Other Poems", "The Raven; with literary and historical commentary", "The Raven (1884)" (none titled "The Raven (Poe)") |
| PD-08 | PASS | "On its way" four times (Dracula, Emma, Persuasion, The Time Machine); then "Couldn't add the book" with "Today's limit of 5 books is reached; try again tomorrow"; the recent list shows five books and no Moby Dick |
| PD-09 | PASS | "...You can browse them here; adding one to the library takes the right to upload books, so ask someone who has it." Results are listed, with no "Add to library" button. |
| PD-10 | PASS | "You don't have access to this book." (with "Its library isn't shared with you. Ask the server's owner if you think it should be."); no book details shown |

## Triage

| Case | Result | Verdict | Why | Done |
|---|---|---|---|---|
| PD-06 | BLOCKED | **plan** | As RD-01: the reader opened at /ebook-reader/book/<id>, but its text is not in a snapshot. | Plan fixed. |
