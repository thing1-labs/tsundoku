import type {Page, Route} from '@playwright/test';

import {createLoginAndBooksScenario, installLoginAndBooksRoutes} from './login-and-books.fixture';

// Tsundoku (hl-env.4.3): open an EPUB in the reader, turn a page, and save progress. The app shell
// comes from the login-and-books scenario (its book 1 is an EPUB); this file answers only what
// the reader asks for, and fails on any other reader call. The book is built here, at test time:
// three short chapters of text written for the test, so no real book is involved.

export type ReadABookScenario = {
  shell: ReturnType<typeof createLoginAndBooksScenario>;
  epub: Buffer;
  /** Request bodies the reader sent to save progress, for assertions. */
  progressSaves: Array<Record<string, unknown>>;
};

// --- a minimal EPUB: a zip with every entry stored (no compression), which EPUB allows ---

const CRC_TABLE = Array.from({length: 256}, (_, n) => {
  let c = n;
  for (let k = 0; k < 8; k++) {
    c = c & 1 ? 0xedb88320 ^ (c >>> 1) : c >>> 1;
  }
  return c >>> 0;
});

function crc32(data: Buffer): number {
  let c = 0xffffffff;
  for (const byte of data) {
    c = CRC_TABLE[(c ^ byte) & 0xff] ^ (c >>> 8);
  }
  return (c ^ 0xffffffff) >>> 0;
}

function storedZip(entries: Array<[string, string]>): Buffer {
  const locals: Buffer[] = [];
  const centrals: Buffer[] = [];
  let offset = 0;
  for (const [name, text] of entries) {
    const data = Buffer.from(text, 'utf8');
    const fileName = Buffer.from(name, 'utf8');
    const crc = crc32(data);
    const local = Buffer.alloc(30);
    local.writeUInt32LE(0x04034b50, 0);
    local.writeUInt16LE(10, 4);           // version needed
    local.writeUInt32LE(crc, 14);
    local.writeUInt32LE(data.length, 18); // compressed size (stored)
    local.writeUInt32LE(data.length, 22);
    local.writeUInt16LE(fileName.length, 26);
    const central = Buffer.alloc(46);
    central.writeUInt32LE(0x02014b50, 0);
    central.writeUInt16LE(20, 4);
    central.writeUInt16LE(10, 6);
    central.writeUInt32LE(crc, 16);
    central.writeUInt32LE(data.length, 20);
    central.writeUInt32LE(data.length, 24);
    central.writeUInt16LE(fileName.length, 28);
    central.writeUInt32LE(offset, 42);
    locals.push(local, fileName, data);
    centrals.push(central, fileName);
    offset += local.length + fileName.length + data.length;
  }
  const centralSize = centrals.reduce((n, b) => n + b.length, 0);
  const end = Buffer.alloc(22);
  end.writeUInt32LE(0x06054b50, 0);
  end.writeUInt16LE(entries.length, 8);
  end.writeUInt16LE(entries.length, 10);
  end.writeUInt32LE(centralSize, 12);
  end.writeUInt32LE(offset, 16);
  return Buffer.concat([...locals, ...centrals, end]);
}

function chapter(n: number): string {
  // long enough that a chapter fills more than one page, so "next" turns a page
  const paragraphs = Array.from({length: 40}, (_, i) =>
    `<p>Chapter ${n}, paragraph ${i + 1}. This sentence was written for a browser test and ` +
    'says nothing at all, at some length, so that the reader has text to lay out in pages.</p>').join('\n');
  return `<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"><head><title>Chapter ${n}</title></head>
<body><h1>Chapter ${n}</h1>
${paragraphs}
</body></html>`;
}

export function buildTestEpub(): Buffer {
  const ids = [1, 2, 3];
  return storedZip([
    ['mimetype', 'application/epub+zip'],
    ['META-INF/container.xml', `<?xml version="1.0"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
</container>`],
    ['OEBPS/content.opf', `<?xml version="1.0" encoding="utf-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="id">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="id">urn:uuid:00000000-0000-4000-8000-000000000001</dc:identifier>
    <dc:title>The Mock EPUB</dc:title>
    <dc:language>en</dc:language>
    <meta property="dcterms:modified">2026-01-01T00:00:00Z</meta>
  </metadata>
  <manifest>
    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>
${ids.map(n => `    <item id="ch${n}" href="ch${n}.xhtml" media-type="application/xhtml+xml"/>`).join('\n')}
  </manifest>
  <spine>
${ids.map(n => `    <itemref idref="ch${n}"/>`).join('\n')}
  </spine>
</package>`],
    ['OEBPS/nav.xhtml', `<?xml version="1.0" encoding="utf-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
<head><title>Contents</title></head>
<body><nav epub:type="toc"><ol>
${ids.map(n => `<li><a href="ch${n}.xhtml">Chapter ${n}</a></li>`).join('\n')}
</ol></nav></body></html>`],
    ...ids.map(n => [`OEBPS/ch${n}.xhtml`, chapter(n)] as [string, string]),
  ]);
}

export function createReadABookScenario(): ReadABookScenario {
  const shell = createLoginAndBooksScenario();
  // the reader reads the user's EPUB preferences; paginated with one column, so "next" turns a page
  const userSettings = shell.user['userSettings'] as Record<string, unknown>;
  userSettings['perBookSetting'] = {epub: 'Global', pdf: 'Global', cbx: 'Global'};
  userSettings['ebookReaderSetting'] = {
    lineHeight: 1.5, justify: false, hyphenate: false, maxColumnCount: 1, gap: 0.05, fontSize: 18,
    theme: 'gray', maxInlineSize: 720, maxBlockSize: 1440, fontFamily: null, isDark: false,
    flow: 'paginated', tapToTurnPage: false,
  };
  return {shell, epub: buildTestEpub(), progressSaves: []};
}

function asJson(route: Route, body: unknown, status = 200): Promise<void> {
  return route.fulfill({status, contentType: 'application/json', body: JSON.stringify(body)});
}

export async function installReadABookRoutes(page: Page, scenario: ReadABookScenario): Promise<void> {
  await installLoginAndBooksRoutes(page, scenario.shell);
  // registered last, so it is asked first; everything it does not know falls through to the shell
  await page.route('**/api/**', async route => {
    const request = route.request();
    const url = new URL(request.url());
    const method = request.method();
    const {pathname} = url;

    if (pathname === '/api/v1/books/1/content' && method === 'GET') {
      await route.fulfill({status: 200, contentType: 'application/epub+zip', body: scenario.epub});
      return;
    }
    if (pathname === '/api/v1/custom-fonts' && method === 'GET') {
      await asJson(route, []);
      return;
    }
    if (pathname === '/api/v1/books/1/viewer-setting' && method === 'GET') {
      await asJson(route, {});
      return;
    }
    if (pathname === '/api/v1/books/1' && method === 'GET') {
      await asJson(route, scenario.shell.books[0]);
      return;
    }
    // the reader's side panels: nothing saved yet
    if ((pathname === '/api/v1/bookmarks/book/1' || pathname === '/api/v1/annotations/book/1'
         || pathname === '/api/v2/book-notes/book/1') && method === 'GET') {
      await asJson(route, []);
      return;
    }
    if (pathname === '/api/v1/books/progress' && method === 'POST') {
      scenario.progressSaves.push(request.postDataJSON() as Record<string, unknown>);
      await route.fulfill({status: 204});
      return;
    }
    // anything else goes to the shell, which fails on what it does not know
    await route.fallback();
  });
}
