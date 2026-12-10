# Integration API (for acquisition tools)

Tsundoku keeps a list of the books people want. When an admin approves one (**Get**), it joins
the **queue**. Tsundoku does not download anything itself. A separate tool reads the queue, finds
and downloads the books, and reports back, so everyone can see how their request is going. The
tool can be Tsundoku's own add-on (planned), LazyLibrarian or Readarr with a small adapter, or a
script of your own.

This page is for whoever writes such a tool.

## Getting a token
An admin makes one token per tool with `POST /api/v1/tsundoku/integrations` and
`{"name": "My tool"}` (or in Settings → Integrations → Manual tokens). A service added from the
integrations gallery gets its token when it is added (see below). The token (`tsk_` followed by 43
characters) is shown **once**. Store it like a password. Revoking it shuts the tool out at once.

A token can only use the endpoints on this page. It cannot sign in, read the library or act as a
user. A user's login does not open these endpoints either.

Send the token with every request, in either header:
```
Authorization: Bearer tsk_...
X-Api-Key: tsk_...
```
A wrong or revoked token gets `401`. After five wrong tokens in 15 minutes, the address gets `429`
for the rest of that window.

All paths below start with `/api/v1/tsundoku/integration`.

## Check the token
`GET /ping` returns `{"integration": "My tool", "api": "1"}`.

## Read your settings (services added from the gallery)
`GET /settings` returns the settings an admin set for this service on Settings → Integrations
(hl-67n.105):
```json
{"integration": "Tsumu", "version": "1.0.0",
 "values": {"poll_seconds": 120, "prowlarr_url": "http://prowlarr:9696"},
 "secrets": {"prowlarr_api_key": "..."}}
```
Keys are the manifest's setting keys; unset values are absent, defaults are filled in. Secrets
are sent only here, only to the token of the service they belong to. A token made by hand (not
from the gallery) gets `404`; a service an admin switched off gets `403`. Read it at start and
again now and then (every few minutes is fine): an admin can change settings at any time.
Settings from the service's own environment should win, so a compose-only setup keeps working.

## Read the queue
`GET /queue` lists the approved books the library still lacks, oldest approval first. A book
leaves the queue on its own once the library has what was asked for, or when the request is
withdrawn.

```json
{
  "books": [
    {
      "id": "hardcover:427588",
      "catalog": "hardcover",
      "catalogBookId": "427588",
      "title": "Dune",
      "authors": ["Frank Herbert"],
      "series": {"name": "Dune", "position": 1.0},
      "releaseYear": 1965,
      "language": "en",
      "needs": ["EBOOK"],
      "inLibrary": [],
      "requestedBy": [{"name": "Alice", "formats": "EBOOK", "requestedAt": "2026-11-30T14:02:11Z"}],
      "queuedAt": "2026-11-30T15:40:00Z",
      "status": null,
      "statuses": []
    }
  ]
}
```

- **`id`** is the book's id in every other call. It contains a colon; that is fine in a URL path.
- **`needs`** says what to fetch:
  - `EBOOK`, `AUDIOBOOK`, or both: that kind exactly. (A requester's `formats` is `BOTH` when they asked for the two.)
  - `ANY`: either kind will do.

  A book with an ebook already in the library can still need an audiobook.
- **`inLibrary`** lists the kinds the library already has.
- **`language`** is the language to fetch the book in, as a two- or three-letter code: the first
  requester's choice on the discovery pages, else `en`. Skip releases in another language; a
  translation is a book of its own and is only fetched when someone asks for it.
- **`title`** and **`authors`** follow the catalogue: Tsundoku refreshes them daily, so a book can
  come back under a corrected title.
- **`statuses`** is the latest report per format (`format` is `EBOOK`, `AUDIOBOOK` or `null`), **`status`** the newest of them.
  After a retry the failed ones are gone from `statuses`: try those formats now.
- **`status`** is the latest report on the book (see below), or `null` before the first one and after
  an admin asked for a retry. If you are waiting before trying a failed book again and its status
  is `null`, try it now.
- `GET /queue/{id}` returns one book in the same shape. It answers `404` once the book has left
  the queue.

Match on title and author together, not title alone: several unrelated books share titles. Ebook
requests should only accept ebook formats (EPUB, AZW3, MOBI, PDF), never comic archives.

## Report progress
`POST /queue/{id}/status`:
```json
{"state": "DOWNLOADING", "progress": 40, "release": "Frank Herbert - Dune (retail).epub"}
```

| state | when |
|---|---|
| `SEARCHING` | looking for a release |
| `DOWNLOADING` | a release went to the download client; `progress` is 0 to 100 |
| `IMPORTED` | the file was handed to the library (BookDrop) |
| `FAILED` | gave up; put the reason in `message` |

- `message` and `release` are optional, up to 500 characters each.
- `file` is optional and goes with `IMPORTED`: the name (no path) of the file or audiobook folder you put in BookDrop. With it, an
  import answers the request even if its metadata gives the book another title. One file per report.
- `format` is optional: `EBOOK` or `AUDIOBOOK`. Give it when you fetch both, so that one's report does not
  replace the other's. A report without it covers the whole book, until one with a format arrives.
- `progress` is kept only with `DOWNLOADING`.
- The response is the book's new status.
- `404` means the book is no longer queued: stop working on it.
- Report as often as you like. Each change of state or message is kept as history, while
  progress updates only change the current status.
- After `FAILED`, a later report (a retry) replaces it.

`GET /queue/{id}/history` returns every recorded report, oldest first.

## Delivering the file
Put the downloaded file in Tsundoku's BookDrop folder and report `IMPORTED`. BookDrop files the
book into the library, and the book leaves the queue once the library has it.

**An audiobook of several files** goes in as one folder (hl-67n.62.2): the audio files side by side (mp3, m4a, m4b or
opus), with a cover if there is one, no ebook and no audio in subfolders. Copy it under a hidden name (`.Name.part`) and
rename it when it is complete. Report the folder's name as `file`. A folder of m4b files with different titles is read
as a series, one book per file, as in a library scan.

## Versions
This is version `1` of the API (`/ping` says which). Fields may be added; existing ones will not
change meaning without a new version.
