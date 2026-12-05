<p align="center"><img src="../assets/logo-with-text-light.svg" alt="Tsundoku" height="72"></p>

# Tsundoku

*Tsundoku* (積ん読): Japanese for buying books and letting them pile up, unread.

Tsundoku is a self-hosted ebook and audiobook library. It is a fork of
[Grimmory](https://github.com/grimmory-tools/grimmory), which is itself a fork of
[BookLore](https://github.com/booklore-app/booklore). Grimmory provides the library, the readers
and players, the device sync (KOReader, Kobo, OPDS) and the metadata handling. Tsundoku adds
the other side: it shows the books you don't have yet, by the authors and in the series you
read, and keeps a list of the ones you want. Tsundoku doesn't download anything; other tools can
pick up approved requests through its [integration API](../docs/integration-api.md).

**Status:** early development. Used every day by its author; not yet tested by anyone else.
Expect rough edges.

## What Tsundoku adds
- **Discovery:** search for any author, series or book, including ones you don't own. Author
  and series pages show every book in reading order, with the ones you own marked.
- **Series progress:** each series card shows how many of its books you own and have read.
- **Wants and requests:** a "want" list per user, import of your Hardcover "Want to Read" shelf,
  and a queue where an admin approves or declines other users' requests. Approving marks a book
  as queued, and tools connected through the integration API can read the queue and report
  back, so everyone sees how their request is going.
- **One book, every edition:** the ebook and audiobook of the same book shown as one.
- **Authors and series:** link the authors and series in your library to their catalogue
  entries, and fetch missing author bios and photos in bulk.
- **Fix Match:** correct a book matched to the wrong title or author; your choice stays put.
- **Review Matches:** an admin page listing books whose match looks wrong, books with no match,
  and matches that were turned down, so bad data gets found rather than shown.
- **Report a problem:** a single file with the description, screenshots and recent logs, with
  passwords, keys and addresses removed. Nothing is sent anywhere.

Planned: app passwords per device, and an Audiobookshelf-compatible API for apps such as Listen
and Lissen.

Most discovery features use [Hardcover](https://hardcover.app); a free API key is enough.

## Installing
See [`deploy/tsundoku/README.md`](../deploy/tsundoku/README.md) for the install kit and
[`deploy/tsundoku/TESTING.md`](../deploy/tsundoku/TESTING.md) for what to try. Tsundoku's
database changes cannot be undone: once a Grimmory database has run Tsundoku, it stays on
Tsundoku.

## Relationship to upstream
- Tsundoku tracks Grimmory's `develop` branch and merges it every week or two. Our own code
  lives in its own packages and folders where possible, to keep that easy; each change to an
  upstream file is marked with a `TSUNDOKU:` comment.
- Generic fixes (bugs and security fixes) are offered upstream where that makes sense, following
  Grimmory's [contribution](https://github.com/grimmory-tools/grimmory/blob/develop/CONTRIBUTING.md)
  and [AI usage](https://github.com/grimmory-tools/grimmory/blob/develop/AI_POLICY.md) policies.
- Please report problems with Tsundoku here, not to Grimmory. How to contribute:
  [CONTRIBUTING.md](../CONTRIBUTING.md); security reports: [SECURITY.md](../SECURITY.md).

## Licence
AGPL-3.0, the same as Grimmory (see [LICENSE](../LICENSE) and [NOTICE](../NOTICE)). Anyone who
uses a running instance of Tsundoku over a network is entitled to its complete source code
(AGPL section 13). Files we change keep their original notices.

Tsundoku's Hardcover queries and its approach to Hardcover's rate limit are adapted from
[Bindery](https://github.com/vavallee/bindery) (MIT, see
[`licenses/Bindery-MIT.txt`](../licenses/Bindery-MIT.txt)).

`backend/src/main/java/org/grimmory/pdfium4j/internal/PdfDocumentXmp.java` is a modified copy of
the class of the same name from [pdfium4j](https://github.com/grimmory-tools/pdfium4j) 1.3.0
(Apache License 2.0). It replaces the library's version to make large PDFs scan quickly, and goes
away once pdfium4j ships an equivalent fix.

## Authorship
Tsundoku was conceived and specified by Jarod King, who also directs and tests it. It is
implemented with Claude (Anthropic) via Claude Code: design, backend, frontend, research and
documentation. Commits co-authored by Claude are marked as such in the history. Copyright in
Tsundoku's own changes is Jarod King's; they are licensed under AGPL-3.0 like the rest.

All credit for the base application belongs to the Grimmory and BookLore contributors.
