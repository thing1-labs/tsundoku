# pdfium4j: XMP fallback scan fix (not yet sent)

**Status:** ready to offer upstream, **not sent**. Jarod decides when, and from which GitHub account
(never `jarodking-homelab`). Tracked in hl-67n.20.

**Upstream:** https://github.com/grimmory-tools/pdfium4j (Apache-2.0). The patch applies cleanly to
tag `v1.3.0` and to `main` as of 2026-11-13 (`git apply --check`).

**In Tsundoku:** the same code ships as a shadow class,
`backend/src/main/java/org/grimmory/pdfium4j/internal/PdfDocumentXmp.java` (commits ff2e2772e and
f5db71b16, branch `fix/scan-pdf-xmp-and-hidden-folders`). Delete it once upstream releases a fix.

## The problem

`PdfDocument.xmpMetadata()` falls back to `PdfDocumentXmp.computeFallbackXmp()` when PDFium
returns no catalog XMP. For files larger than the 256 KiB tail window, that maps the whole file and
runs `extractXmpFromSegment()`, which has two costs:

1. **It rescans to the end of the file for every block it finds.** Each loop iteration calls
   `indexOf` for all three start markers (`<?xpacket begin`, `<x:xmpmeta`, `<rdf:RDF`) from the
   current position. A marker that doesn't occur again is searched to the end of the file every time.
   Comic and scanned-book PDFs carry an XMP packet in nearly every page image (JPEG APP1), so a
   900 MB file is read hundreds of times.
2. **It reads one byte at a time through `MemorySegment.get`.** That's fine in a small program. In an
   application that uses heap, native and mapped segments, the call site becomes megamorphic and the
   loop runs about 10x slower.

Seen in Grimmory: a library scan spent 1–2 minutes per large comic PDF. 100% of thread-dump
samples of the scan thread were in `findEarliestBlockStart` → `indexOf`.

## The fix (patch)

- `Searches`: per extraction, remember for each pattern the last search start and its result. The
  first match at or after `from` is also the first match at or after any later start up to that
  match, and "not found from `from`" stays true for any later start. Searches only move forward, so
  each pattern is scanned about once. **Results are unchanged.**
- `indexOf`: copy the segment into a heap array in blocks (4 KiB doubling to 1 MiB) and search the
  array, instead of calling `MemorySegment.get` per byte.

## Evidence

| File | Size | Original | Patched | Output |
|-|-|-|-|-|
| Hellboy: Weird Tales | 915 MB | 89.2 s | 2.4 s | identical (SHA-256 `0473ba02…`) |
| Tales from the Outerverse | 850 MB | 85.2 s | 2.0 s | identical (SHA-256 `ec7ece06…`) |

Timed with a JIT profile like an application's: first warmed with heap, native and mapped segments
(`XmpBench` below). In a cold standalone JVM the original takes 6.7–7.2 s and the patched version
2.6–3.6 s.

**Equivalence tests** (in Tsundoku: `backend/src/test/java/org/booklore/tsundoku/pdf/`):
- 20,000 random byte sequences built from marker fragments, noise and padding. Patched
  `extractXmpFromSegment` must equal the unmodified 1.3.0 class byte for byte. It does.
- 40 generated files, some above the 256 KiB tail window: `computeFallbackXmp` must be equal. It is.
- Worst case, 500 packets in about 32 MB with no closing `</rdf:RDF>`: under 1.1 s.

## When sending

- Upstream uses Spotless (google-java-format) and has CI. Run `./gradlew spotlessApply test` first.
- The equivalence test needs the old implementation as its reference, so upstream would only want a
  speed or regression test. The worst-case test above ports directly.
- Grimmory's AI policy requires disclosing AI help and a human who understands the change. Mention
  that this was written with Claude and reviewed by Jarod.

## XmpBench (how the timings were taken)

`XmpBench.java` warms `PdfDocumentXmp.extractXmpFromSegment` with heap, native, mapped and
read-only segments (3,000 rounds each), then times `computeFallbackXmp(path, null)` per file and
prints seconds, size and SHA-256. Run it with `--enable-preview --source 25`, with the pdfium4j jars
on the classpath, and the patched classes first for the "patched" run.
