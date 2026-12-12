# Section 4: reading, and the Wanted page

Start state: **base**. Cases build on each other in order.

### RD-01 · An ebook opens and its pages turn
Start: base · Account: reader · Source: code (book.readAction.read)
1. Sign in as `reader`.
2. Search for `Pride and Prejudice` (the search box at the top) and open the book.
3. Click **Read**.
4. Move the mouse to the bottom edge of the page: a bar with a percentage appears. Note the percentage.
5. Go to the next page three times (the Right arrow key), then show the bar again.
Expect: the reader opens with "Pride and Prejudice" in the bar at the top (move the mouse to the top edge to show
it), and the percentage is higher than in step 4.
(The book's own text may not show in a snapshot: judge by the title and the percentage.)

### RD-02 · Reading progress is kept
Start: as left · Account: reader · Source: code (book.readAction.continueReading)
1. Close the reader (the back arrow or close button) to return to the book's page.
2. Reload the page.
Expect: the button that said "Read" now says "Continue" or "Continue Reading".

### RD-03 · An audiobook offers Listen
Start: as left · Account: reader · Source: code (tsundoku.bookPage.listen)
1. Search for `The Time Machine` and open the audiobook (M4B) result.
Expect: a "Listen" button, not "Read".

### RD-04 · A book that is not on the server says so
Start: as left · Account: reader · Source: code (tsundoku.bookAccess.missing)
1. Open http://tsundoku-fresh:6060/book/999999.
Expect: "This book isn't on the server any more." and a "Back to the dashboard" link, not an endless spinner.

### RD-05 · A user with one library can read in it
Start: as left · Account: guest · Source: rule (state base: guest has Books)
1. Log out. Sign in as `guest`.
2. Search for `Dracula`, open the book and click **Read**.
Expect: the reader opens with "Dracula" in the bar at the top, and the bar at the bottom shows a percentage. (Judge
by these, as in RD-01.)

### WNT-01 · A reader's Wanted page starts empty
Start: as left · Account: reader · Source: code (tsundoku.wants.page.*)
1. Log out. Sign in as `reader`.
2. Click **Wanted** in the side menu.
Expect: "Wanted", "Books you asked for. An admin decides whether to get them.", "Nothing on your list yet.",
and no "Requests" tab.

### WNT-02 · The admin's Wanted page has Requests
Start: as left · Account: owner · Source: code (tsundoku.wants.page.*)
1. Log out. Sign in as `owner`.
2. Click **Wanted** in the side menu.
Expect: "Your list, and the books other people asked for.", with tabs "My List", "History" and "Requests".

### WNT-03 · The History tab starts empty
Start: as left · Account: owner · Source: code (tsundoku.wants.page.history*, hl-67n.13.2)
1. Click the **History** tab.
Expect: "Books from your list that are now in the library, newest first." and "Nothing has arrived yet."
