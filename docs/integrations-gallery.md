# Integrations gallery (design, 2026-12-08)

Admins browse published integrations, add one from the official list or from a file, and set
it up on **Settings → Integrations**. Integrations have no screens of their own: each one is a
section of that page (one collapsible panel per integration, a tab bar once there are more than
a few).

The first three: **Tsumu** (acquisition), **Public domain ebooks**, **Public domain audiobooks**.

## Two kinds of integration

| | Source integration | Service integration |
|---|---|---|
| Example | Public domain ebooks, Public domain audiobooks | Tsumu |
| What it is | A manifest: which catalogues to read, how to map their records, which files to fetch | A program that runs as its own container |
| Who runs it | Tsundoku, with built-in, tested code per protocol (OPDS, LibriVox JSON, Gutenberg catalogue) | Itself; it calls the integration API with its own token |
| Code downloaded from the internet runs inside Tsundoku | **Never** | **Never** (the admin installs the container, as today) |
| Settings | Stored by Tsundoku, used by Tsundoku | Stored by Tsundoku, fetched by the service (`GET /api/v1/tsundoku/integration/settings`) |

This keeps the risk of "add an integration" small: a source manifest can only name catalogue
URLs and fields; it cannot run code. A service integration is code, but the admin installs it
deliberately, the same way as Tsundoku itself, and it only gets the scopes its token grants.

## The manifest (`tsundoku-integration.json`)

```json
{
  "id": "public-domain-ebooks",
  "name": "Public domain ebooks",
  "version": "1.0.0",
  "kind": "source",                      // or "service"
  "publisher": "Tsundoku",
  "description": "...",
  "homepage": "https://...",
  "contacts": ["www.gutenberg.org", "standardebooks.org"],   // every host it may reach
  "scopes": ["library:add"],             // what its token may do (service) or what it does (source)
  "library": {"default_name": "Public Domain", "formats": ["EBOOK"]},
  "settings": [                          // rendered as the panel's form
    {"key": "gutenberg", "type": "bool", "label": "Project Gutenberg", "default": true},
    {"key": "se_email", "type": "secret", "label": "Standard Ebooks Patrons Circle e-mail", "optional": true}
  ],
  "sources": [ ... ]                     // source kind only: protocol + endpoints
}
```

Setting types: `bool`, `int` (min/max), `string`, `enum`, `secret` (stored encrypted, shown
as set/not set, never sent back to the browser), `path`, `library`.

## The gallery

- **Official list:** `integrations/index.json` in the public Tsundoku repository, fetched from
  GitHub when the admin presses **Refresh** (never in the background). Each entry: id, name,
  version, kind, summary, manifest URL, and the manifest's **SHA-256**.
- **Download:** Tsundoku fetches the manifest, checks its SHA-256 against the index, validates
  it (below) and shows it to the admin before adding: what it contacts, what it may do, its
  settings. Nothing is enabled until the admin presses **Add**.
- **From a file:** the admin uploads a manifest. It goes through the same validation, is marked
  **Unofficial** with a plain warning, and is only accepted when **Allow unofficial
  integrations** is on (off by default).
- **Updates:** Refresh shows "update available"; updating shows what changed (contacts, scopes,
  settings) before the admin accepts.

### Validation (every manifest, official or not)
- JSON schema check; unknown fields rejected; size limit (64 KB).
- Every URL `https:`; hosts must be in `contacts`; no IP literals, no `localhost`, no private or
  link-local addresses after DNS resolution (so a manifest cannot reach the admin's own LAN).
- Files fetched only with allowed types (`epub`, `pdf`, `mp3`, `m4b`, `m4a`, `ogg`) and size
  limits; everything lands in BookDrop or the integration's library, never elsewhere.
- Source protocols are a fixed list built into Tsundoku; a manifest naming another is rejected.

### Trust, step 2 (recommended, later)
A checksum from the same index only proves the download wasn't damaged. To prove the index
itself is genuine, the release pipeline signs `index.json` (Ed25519) and Tsundoku ships the
public key. Unofficial manifests stay possible, at the admin's own risk, behind the toggle.

## Tsumu as the first service integration
- Tsumu's settings (Prowlarr, SABnzbd, Deluge, formats and sizes, schedule, preferences) move
  to its panel. Tsumu already layers a settings file under its environment variables; it will
  fetch the same values from Tsundoku with its token instead (environment still wins, so a
  compose-only setup keeps working).
- Secrets (Prowlarr, SABnzbd, Deluge) are stored encrypted by Tsundoku and sent only to Tsumu's
  token.
- The panel shows Tsumu's last check-in and errors, from the reports it already sends.

## Public domain ebooks

**Nothing is downloaded in bulk** (Jarod, 12-08). Users see a list of available titles, built
from catalogue data only, to browse and search. **Clicking a book queues its download** into the
Public Domain library. **No admin approval is needed**, provided the library's disk has room:
Tsundoku checks free space against the file's size (or an estimate) plus a reserve before
queueing, and refuses with a plain message when it does not fit. The queue runs one download at
a time per source, which also keeps us inside each source's terms.

Adding it creates a library **Public Domain** (name and folder editable; the admin picks the
folder when adding). Sources, each with an on/off switch, all on by default:

| Source | How Tsundoku reads it | Limits we keep |
|---|---|---|
| Project Gutenberg | The weekly `pg_catalog.csv` (one download a week), searched locally; the EPUB fetched when someone adds a book | Proper User-Agent with a contact URL; one request per user action; more than ~100 books a day from a mirror, per Gutenberg's terms |
| Standard Ebooks | OPDS 2.0 (`Accept: application/opds+json`) | The full feed needs a Patrons Circle login: the setting takes the admin's e-mail. Without it the switch stays on but covers only new releases (decision 3) |
| Wikisource | EPUB export of a work | Polite rate (1 request/s) |

Search: public domain results also appear in Discover with an **Add to library** button (same queue). Wanted books
that turn out to be public domain can be fulfilled from here automatically (a switch; on by
default), before any paid or indexer source.

## Public domain audiobooks
Same pattern: a browsable list, one click queues one book, no admin approval while space allows; library **Public Domain** by default (books keep ebook and audiobook together).

| Source | How | Limits |
|---|---|---|
| LibriVox (built, 1.1.0) | The whole catalogue from `api/feed/audiobooks` (JSON), 500 per page with a 2-second pause, weekly and on first use; searched here by title or author (LibriVox's own search matches whole titles or their start only). A book's sections come from its Internet Archive item: the metadata names the file server, which is asked directly (no redirects), and the MP3s in the chosen quality (64kb, or 128kb/VBR) go into a hidden `.part` folder that is renamed into place when complete and imported as one audiobook. A one-section book is a single MP3. | 2 s between catalogue pages; one book at a time; daily limit (default 10); free-space check from LibriVox's running time, again from the real file sizes before downloading |
| Internet Archive (other public domain audio collections) | Advanced search API | not built (placeholder source) |
| Project Gutenberg audio books | Same catalogue file as above (audio entries) | not built (placeholder source) |

Audiobooks share the Public Domain page: LibriVox appears as a source next to the ebook sources once the
integration is added. The download list and the "already added" state are shared with ebooks.

## Decisions (Jarod, 2026-12-08)
1. **Two kinds; no downloaded code runs inside Tsundoku.** Service integrations run in their own
   container.
2. **The official list** is `integrations/index.json` in the Tsundoku repository.
3. **Standard Ebooks** uses the admin's own Patrons Circle e-mail. Asking them about access for
   the project is open (hl-67n.105.6).
4. **Signing the index** comes in step 2; every manifest gets a SHA-256 from the start.
5. **One shared Public Domain library** for ebooks and audiobooks.

### Service integrations on small setups
A service integration is a separate project with its own install. Tsundoku's install kit does
**not** bundle Tsumu or any other service; Tsundoku and its API are ready for them. To keep that
practical on small homelabs:
- **Token:** adding a service in the gallery issues its token, shown once with the settings it
  needs.
- **Compose snippet:** its panel shows a copy-paste compose snippet with the Tsundoku URL and token
  filled in, for Docker Compose, Portainer, Unraid and Synology users.
- **Resource figures:** its gallery entry states memory and image size. Tsumu measured on
  2026-12-08: 20 MB of memory at idle, a 46 MB image.
- **Multi-arch:** every official image is built for amd64 and arm64 (hl-67n.105.7).

## Where things are (as built, hl-67n.105.2)
- **The official list** ships inside Tsundoku at
  `backend/src/main/resources/tsundoku/integrations/index.json`, one folder per integration
  with its `tsundoku-integration.json`. **Refresh** fetches the same file from the public
  repository (setting `tsundoku.gallery.index-url`); a newer version there wins. Manifests named
  by a fetched list must be on the same site as the list.
- **Changing a manifest:** edit it, then put its new SHA-256 in `index.json` and raise its
  version. `GalleryBundleTest` fails if they disagree.
- **Secrets** are sealed with AES-GCM before they reach the database. The key is
  `<data folder>/tsundoku/integration-secrets.key` (made on first use, owner-only), or
  `TSUNDOKU_SECRETS_KEY` (32 bytes, base64). Back it up with the data folder. If it is lost, the
  admin enters the secrets again; nothing else breaks.
- **Endpoints:** admins use `/api/v1/tsundoku/gallery/...`; services read their settings with
  `GET /api/v1/tsundoku/integration/settings` (docs/integration-api.md).

## Public domain ebooks as built (hl-67n.105.4, step 1: Project Gutenberg)
- **Admin:** add *Public Domain Ebooks* in the gallery, then on its panel choose the **library** the books go
  to (create one called "Public Domain" first if you want them apart), the free-space reserve and the daily
  limit. Books land in `<library folder>/Project Gutenberg/<Author> - <Title> (pg<id>).epub` and are imported
  at once, as if the folder were watched.
- **Users:** **Public Domain** in the menu. Search by title or author, filter by language, **Add to library**.
  No approval. Refused, with a plain message, when: the user cannot see that library, the daily limit is
  reached (all users together; failed tries count, to spare the source), or the disk would drop below the
  reserve (25 MB is assumed per book, since Gutenberg does not list sizes). The same book is fetched once:
  clicking it again while it waits, downloads or is in the library changes nothing; a failed one can be tried again.
- **Catalogue:** `pg_catalog.csv.gz` (about 6 MB, about 75,000 books), fetched in the background the first time
  someone opens the page, then when it is a week old (and Sundays at 05:15). A failed fetch keeps the old list and
  is not retried for 6 hours. Stored in `tsundoku_pd_title`; nothing else is kept from Gutenberg.
- **Fetching:** one book at a time, in order, on one worker thread; `-images-3.epub` first, the plain EPUB when
  Gutenberg's CDN refuses a big file (503). Only the integration's declared hosts, https, no redirects, public
  addresses only (SafeFetcher). The file must start like a ZIP (an EPUB), or it is deleted.
- **Next:** Standard Ebooks (see "Standard Ebooks as built" below; hl-67n.105.4.2),
  public domain results in Discover, then audiobooks (hl-67n.105.5).

## Wikisource as built (hl-67n.105.4, step 2)
- **Search:** live, through English Wikisource's API (`en.wikisource.org/w/api.php`, `list=search`, main namespace);
  nothing is stored here but what users add. Sub-pages ("Work/Chapter") and other namespaces are left out, so a hit
  is a whole work. An empty search lists nothing: there is no browsing a whole wiki.
- **Add:** the request carries Wikisource's numeric page id; the server asks Wikisource for the title, so a client
  cannot choose what is fetched. Same checks as Gutenberg (access, daily limit, free space, once per book).
- **Fetching:** Wikisource's own export tool (`ws-export.wmcloud.org`, `format=epub-3`) builds the EPUB on request;
  10-minute limit for long works. Files: `<library folder>/Wikisource/<Title> (ws<page id>).epub`.
- **Etiquette:** Wikimedia asks automated clients for an identifying User-Agent; SafeFetcher sends
  `Tsundoku-gallery/1 (+project URL)`. One request per search or per book, one download at a time.
- **English only** for now: the manifest declares `en.wikisource.org`; other languages need their hosts declared.

## Standard Ebooks as built (hl-67n.105.4.2, step 3)
- **Beta, off by default** (Jarod, 12-08: nobody here has a Patrons Circle membership, so its downloads cannot be
  tried). The manifest marks the source `"beta": true, "enabledByDefault": false` (manifest 1.1.0); the panel shows a
  Beta tag and the Public Domain page calls it "Standard Ebooks (beta)". An admin can still switch it on.
- **Without a Patrons Circle e-mail** (Jarod's choice, 12-08): the public new-releases feed
  (`standardebooks.org/feeds/atom/new-releases`, their 15 newest books), filtered here by the search text. Each book
  links to its page on Standard Ebooks; nothing can be added in the app and nothing is stored.
- **With one** (the integration's secret `standard_ebooks_email`): a live search of the whole catalogue through the
  Atom feed `feeds/atom/all?query=…&per-page=50&page=…`. Standard Ebooks asks feed users to "enter your email address
  and leave the password field blank": it goes as an HTTP Basic login with an empty password, on the feed and on the
  download. What a search lists is kept as catalogue rows, so **Add** checks a book against them as for Gutenberg.
  A 401 shows as "did not accept the Patrons Circle e-mail".
- **Ids:** a book is its slug (`author/title[/translator]`), sent as `author~title~translator`; only lower-case
  slugs of 2 to 5 parts are accepted. Migration V14 widens `source_id` to 255 for them.
- **Fetching:** the feeds' "Recommended compatible epub",
  `ebooks/<slug>/downloads/<slug with _ for />.epub?source=feed` (that shape held for all 15 new releases on
  12-08). Files: `<library folder>/Standard Ebooks/<Author> - <Title> (se-<8 hex of the slug's SHA-256>).epub`.
- **Not yet seen working:** a download with a real Patrons Circle e-mail. The feeds page does not say what a
  program gets from a download link (the site's own download pages show a "your download has started" page). The
  EPUB check refuses anything that is not a ZIP, so such a page fails cleanly ("sent something that is not an
  EPUB"). Confirm with Jarod's e-mail on dev.
- **Feeds' rules:** the feeds page states no rate limit; one request per search or per book, one download at a time.
  Never follow the feeds page's hidden "honeypot" link (it bans the address for 24 hours); the code only fetches
  the URLs above.
