# Section 6: public-domain books

Start state: **public-domain** (the integration is added: library Public domain, Gutenberg and Wikisource on,
5 books a day). Sign in as `owner` first. Cases build on each other in order. Downloads take from a few seconds to
three minutes: when a case says "wait", reload the page every 30 seconds, for at most 5 minutes.

### PD-01 · The page shows the sources that are on
Start: public-domain · Account: owner · Source: code (tsundoku.publicDomain.*), seen (round 4 part 4)
1. Click **Public Domain** in the side menu.
2. Wait until the list stops loading (the first time can take a minute or two).
Expect: the heading "Public Domain"; source choices "Project Gutenberg" and "Wikisource" but not "Standard Ebooks
(beta)"; and a line of the form "Project Gutenberg: <number> books, list from <date>."

### PD-02 · Close matches come first
Start: as left · Account: owner · Source: rule (hl-67n.106.1.13)
1. With **Project Gutenberg** chosen, type `Alice` in **Title or author** and click **Search**.
Expect: "Alice's Adventures in Wonderland" by "Lewis Carroll" is among the first 10 results.

### PD-03 · Title and author together find the book
Start: as left · Account: owner · Source: rule (hl-67n.106.1.13)
1. Search `Frankenstein Shelley`.
Expect: a result "Frankenstein; Or, The Modern Prometheus" (or a title starting "Frankenstein") whose author line
contains "Shelley".

### PD-04 · A search that finds nothing says so
Start: as left · Account: owner · Source: code (tsundoku.publicDomain.nothingFound)
1. Search `zzqqxx`.
Expect: "Nothing found. Try part of the title or the author's last name."

### PD-05 · A book is added and arrives
Start: as left · Account: owner · Source: code (tsundoku.publicDomain.toast.added*, state.*)
1. Search `Alice`. On "Alice's Adventures in Wonderland" by Lewis Carroll, click **Add to library**.
2. Wait (see the top of this section).
Expect: after step 1, "On its way" with "Alice's Adventures in Wonderland will be in the library shortly."; after
step 2, the row shows "In the library".

### PD-06 · The book is in the Public domain library and opens
Start: as left · Account: owner · Source: rule (state public-domain: library Public domain)
1. Click **Public domain** under "Libraries" in the side menu.
2. Open "Alice's Adventures in Wonderland". **Write down the page's address** (it ends in `/book/<number>`).
3. Click **Read**.
Expect: the book is in the library, and the reader opens with "Alice's Adventures in Wonderland" in the bar at the
top and a percentage in the bar at the bottom (move the mouse to each edge to show them; judge by these, as in RD-01).

### PD-07 · Wikisource leaves out pages that are only lists
Start: as left · Account: owner · Source: rule (hl-67n.106.1.11)
1. Click **Public Domain** in the side menu and choose **Wikisource**.
2. Search `The Raven`.
Expect: before step 2, "Type a title or an author to search Wikisource."; after it, results, none of them titled
exactly "The Raven (Poe)".

### PD-08 · The daily limit is kept
Start: as left · Account: owner · Source: seen (round 4 part 4), code (daily limit message)
1. Choose **Project Gutenberg**. Search and add each of these, one at a time, clicking **Add to library** on the
   first result whose title matches: `Dracula`, `Emma`, `Persuasion`, `The Time Machine`. (With Alice, that is 5.)
2. Search `Moby Dick` and click **Add to library** on the first result.
Expect: step 1 gives "On its way" four times; step 2 gives "Couldn't add the book" with "Today's limit of 5 books
is reached; try again tomorrow".
Check: five downloads recorded today; no sixth.

### PD-09 · A reader may browse but not add
Start: as left · Account: reader · Source: seen (round 4 parts 3 and 4), code (introBrowseOnly)
1. Log out. Sign in as `reader`. Click **Public Domain**.
2. Search `Alice`.
Expect: the text says "adding one to the library takes the right to upload books, so ask someone who has it.",
and there is no "Add to library" button.

### PD-10 · A user without the library cannot open its books
Start: as left · Account: guest · Source: code (tsundoku.bookAccess.forbidden)
1. Log out. Sign in as `guest`.
2. Open the address you wrote down in PD-06.
Expect: "You don't have access to this book." and no book details.
