# Section 2: libraries

Start state: **base**. Sign in as `owner` before the first case. Cases build on each other in order.

### LIB-01 · Both libraries are in the menu
Start: base · Account: owner · Source: rule (state base)
1. Look at the side menu, under "Libraries".
Expect: "Books" and "Public domain" are listed.

### LIB-02 · Books holds every book in its folder
Start: as left · Account: owner · Source: code (122 books in /books/library on the test instance)
1. Click **Books** in the side menu.
2. Wait until the page stops loading.
Expect: the number of books shown for Books (beside its name in the menu, or at the top of its page) is 122.

### LIB-03 · A new library needs a name and a folder
Start: as left · Account: owner · Source: code (libraryCreator.creator.*)
1. In the side menu, click **Create** (the + button), then **Create Library**.
Expect: a dialog "New Library", with "Enter library name" shown and the **Create** button not clickable.

### LIB-04 · A second library called Books is refused
Start: the dialog from LIB-03 · Account: owner · Source: code (libraryCreator.creator.toast.nameExists*)
1. Type `Books` in **Name**.
2. Click **Add folder**. In "Select Directories", open `bookdrop` (go up to the top level first if needed),
   click **Select Current**, then **Select Directories**.
3. Click **Create**.
Expect: "Library Name Exists" with "This library name is already taken.", and no new library in the menu.
Check: still exactly two libraries.

### LIB-05 · A folder that already belongs to a library is refused
Start: the same dialog · Account: owner · Source: code (FolderOverlap, hl-67n.106.1.2)
1. Change **Name** to `Overlap`.
2. Remove the `/bookdrop` folder from the list. Click **Add folder**, open `books`, then `library`, click
   **Select Current**, then **Select Directories**.
3. Click **Create**.
Expect: the library is refused with a message that contains "is already in the library 'Books'", and no
"Overlap" in the menu.
Check: still exactly two libraries.

### LIB-06 · A library is created and scanned
Start: the same dialog · Account: owner · Source: code (libraryCreator.creator.toast.created*)
1. Change **Name** to `Inbox`.
2. Remove the folder in the list. Click **Add folder**, open `bookdrop`, click **Select Current**, then
   **Select Directories**.
3. Click **Create**.
Expect: "Library Created", and "Inbox" appears in the side menu, with no books.

### LIB-07 · A library is deleted
Start: as left · Account: owner · Source: code (book.* delete confirmation)
1. Open the menu of **Inbox** in the side menu (right-click it, or its "…" button) and choose to delete it.
2. Confirm.
Expect: "Inbox" is gone from the side menu; "Books" and "Public domain" are still there.
Check: two libraries; Books still has 122 books.
