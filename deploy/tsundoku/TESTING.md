# Testing Tsundoku

Thank you for trying it. Tsundoku is a self-hosted library for ebooks and audiobooks. It is
built on [Grimmory](https://github.com/grimmory-tools/grimmory), which provides the library,
the readers and players, and the device sync. Tsundoku adds pages for finding the books you
don't have yet and keeping track of the ones you want.

Install it with `tsundoku.sh` (see `README.md`). Your book folders are mounted read-only, so
Tsundoku cannot change them.

## Set up
1. Create the admin account, then add a library: **Settings → Libraries**.
2. Optional, but most of what is new needs it: a free **Hardcover** API key. Sign up at
   hardcover.app, copy the key from **Settings → API** there, and paste it into
   **Settings → Metadata → Hardcover**. Without a key the library works, but the discovery
   pages tell you they need one.

## What to try
Everything here is new in Tsundoku. Where something feels wrong, slow or confusing, that is
what we want to hear about.

**Finding books**
- **Discover** (sidebar): search for an author, series or book, including ones you don't own.
- **Author pages**: every book the author wrote, grouped by series, with the ones you own
  marked. The bio and photo are filled in automatically.
- **Series pages**: the whole series in reading order. "Rest of the series" shows what you are
  missing.
- **Browse All Series**: each card shows how many books of the series you own and how many
  you have read. Series sizes fill in over the first few hours after install.

**Wanting books**
- **Want** on any book you don't own adds it to your list.
- If you use Hardcover, import your "Want to Read" shelf into the list.
- When other people use the same Tsundoku, their requests come to the admin to approve or
  decline.

**Your own library**
- **Combine Editions**: finds the ebook and audiobook of the same book and shows them as one.
- **Fix Match**: when a book was matched to the wrong title or author, pick the right one. A
  match you choose stays put.
- Book pages show where each file lives and offer **Listen** for audiobooks.

**Everything from Grimmory** works as usual: the web reader and audiobook player, OPDS, and
KOReader and Kobo sync.

## Reporting a problem
Open your user menu (bottom of the sidebar) and choose **Report a problem**. Describe what
happened. You can add screenshots and leave out book titles and file names. It saves a single
`.zip` file; nothing is sent from Tsundoku. Send us that file.

The file has your description, your screenshots, the Tsundoku version, and the last few things
the app and server did. Passwords, keys, email addresses and the last two parts of IP addresses
are removed before it is saved.

## Known problems
- Some EPUB files fail to open in the web reader with an error. It is a bug in a library
  Grimmory uses; reading the same book in another app works.
- The first scan of a large library takes a while, and covers keep appearing after it ends.
- Hardcover allows a limited number of lookups a day. On a big library, author photos and
  series sizes can take a day to complete.

## Not in it yet
Per-device app passwords and audiobook apps such as Listen and Lissen are planned and not
part of this test. Tsundoku doesn't download books; other tools can connect through its
[integration API](../../docs/integration-api.md).
