/*
 * Copied from pdfium4j 1.3.0 (https://github.com/grimmory-tools/pdfium4j), Apache License 2.0.
 *
 * Modified for Tsundoku, 2026-11-13: the marker searches remember where each marker was last found,
 * so a fallback scan reads the file about once instead of once per embedded XMP packet, and they
 * search block copies of the file instead of reading it a byte at a time. A 915 MB comic PDF with
 * an XMP packet in every page image took one to two minutes per library scan; the results are
 * unchanged (see PdfDocumentXmpEquivalenceTest).
 *
 * This class shadows the one in the pdfium4j jar (application classes load first). Remove it once
 * pdfium4j ships an equivalent fix.
 */
package org.grimmory.pdfium4j.internal;

import static java.lang.foreign.ValueLayout.JAVA_BYTE;

import java.io.IOException;
import java.lang.foreign.Arena;
import java.lang.foreign.MemorySegment;
import java.nio.channels.FileChannel;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.nio.file.StandardOpenOption;
import org.grimmory.pdfium4j.PdfiumLibrary;

/** Internal helper for XMP metadata extraction and fallback scanning. */
public final class PdfDocumentXmp {

  private static final byte[] XMP_START = "<?xpacket begin".getBytes(StandardCharsets.ISO_8859_1);
  private static final byte[] XMP_END = "<?xpacket end".getBytes(StandardCharsets.ISO_8859_1);
  private static final byte[] XMP_TERM = "?>".getBytes(StandardCharsets.ISO_8859_1);
  private static final byte[] XMPMETA_START = "<x:xmpmeta".getBytes(StandardCharsets.ISO_8859_1);
  private static final byte[] XMPMETA_END = "</x:xmpmeta>".getBytes(StandardCharsets.ISO_8859_1);

  private static final byte[] RDF_START = "<rdf:RDF".getBytes(StandardCharsets.ISO_8859_1);
  private static final byte[] RDF_END = "</rdf:RDF>".getBytes(StandardCharsets.ISO_8859_1);
  private static final long FALLBACK_TAIL_SCAN_BYTES = 256L << 10;
  private static final byte[] EMPTY_BYTE_ARRAY = new byte[0];

  private PdfDocumentXmp() {}

  public static byte[] computeFallbackXmp(Path sourcePath, byte[] sourceBytes) {
    if (sourceBytes != null) {
      return extractXmpFromSegment(MemorySegment.ofArray(sourceBytes));
    }
    if (sourcePath != null) {
      try (FileChannel fc = FileChannel.open(sourcePath, StandardOpenOption.READ);
          Arena arena = Arena.ofConfined()) {
        long fileSize = fc.size();
        if (fileSize <= 0) return EMPTY_BYTE_ARRAY;
        long tailSize = Math.min(fileSize, FALLBACK_TAIL_SCAN_BYTES);
        long tailStart = fileSize - tailSize;
        MemorySegment tail = fc.map(FileChannel.MapMode.READ_ONLY, tailStart, tailSize, arena);
        byte[] tailXmp = extractXmpFromSegment(tail);
        if (tailStart == 0) return tailXmp;

        if (tailXmp.length == 0) {
          // Common case when XMP sits before the tail scan window.
          MemorySegment full = fc.map(FileChannel.MapMode.READ_ONLY, 0, fileSize, arena);
          return extractXmpFromSegment(full);
        }

        // If tail extraction found a canonical xpacket, accept it. Otherwise, run a full-file
        // scan and prefer that result to avoid accidental matches in trailing update sections.
        if (startsWith(tailXmp, XMP_START)) {
          return tailXmp;
        }

        // Fallback for uncommon PDFs where the packet is not in the tail window.
        MemorySegment full = fc.map(FileChannel.MapMode.READ_ONLY, 0, fileSize, arena);
        byte[] fullXmp = extractXmpFromSegment(full);
        return fullXmp.length > 0 ? fullXmp : tailXmp;
      } catch (IOException e) {
        PdfiumLibrary.ignore(e);
      }
    }
    return EMPTY_BYTE_ARRAY;
  }

  public static byte[] extractXmpFromSegment(MemorySegment pdf) {
    long searchFrom = 0;
    byte[] bestFound = EMPTY_BYTE_ARRAY;
    Searches searches = new Searches();

    try {
      while (searchFrom < pdf.byteSize()) {
        long next = findEarliestBlockStart(pdf, searchFrom, searches);
        if (next < 0) break;

        byte[] currentBlock;
        long jump;

        if (matches(pdf, next, XMP_START)) {
          currentBlock = extractXpacketAt(pdf, next, searches);
          jump = XMP_START.length;
        } else if (matches(pdf, next, XMPMETA_START)) {
          currentBlock = extractBlock(pdf, XMPMETA_START, XMPMETA_END, next, searches);
          jump = XMPMETA_START.length;
        } else {
          currentBlock = extractBlock(pdf, RDF_START, RDF_END, next, searches);
          jump = RDF_START.length;
        }

        if (currentBlock.length > 0 && isMeaningfulXmp(currentBlock)) {
          bestFound = currentBlock;
        }
        searchFrom = next + Math.max(1, jump);
      }
    } catch (Exception e) {
      PdfiumLibrary.ignore(e);
    }
    return bestFound;
  }

  private static long findEarliestBlockStart(MemorySegment pdf, long searchFrom, Searches searches) {
    long nextXpacket = searches.indexOf(pdf, XMP_START, searchFrom);
    long nextXmpmeta = searches.indexOf(pdf, XMPMETA_START, searchFrom);
    long nextRdf = searches.indexOf(pdf, RDF_START, searchFrom);

    long next = -1;
    if (nextXpacket >= 0) next = nextXpacket;
    if (nextXmpmeta >= 0 && (next < 0 || nextXmpmeta < next)) next = nextXmpmeta;
    if (nextRdf >= 0 && (next < 0 || nextRdf < next)) next = nextRdf;
    return next;
  }

  private static boolean isMeaningfulXmp(byte[] data) {
    if (data == null || data.length < 50) return false;
    String s = new String(data, StandardCharsets.UTF_8);
    // Must contain actual metadata content, not just an empty RDF wrapper.
    // We look for rdf:Description which is the container for actual properties.
    return s.contains("<rdf:Description") || s.contains(":Description");
  }

  private static byte[] extractXpacketAt(MemorySegment pdf, long start, Searches searches) {
    long afterStart = start + XMP_START.length;
    long end = searches.indexOf(pdf, XMP_END, afterStart);

    if (end >= 0) {
      long term = searches.indexOf(pdf, XMP_TERM, end + XMP_END.length);
      if (term >= 0) {
        return pdf.asSlice(start, term + XMP_TERM.length - start).toArray(JAVA_BYTE);
      }
    }
    return EMPTY_BYTE_ARRAY;
  }

  private static byte[] extractBlock(
      MemorySegment segment, byte[] startPattern, byte[] endPattern, long start, Searches searches) {
    long afterStart = start + startPattern.length;
    long end = searches.indexOf(segment, endPattern, afterStart);

    // Skip unclosed blocks: if another start appears before an end, it's likely
    // a corrupted or partially rewritten stream.
    // RELAXED: only skip if we can't find an end at all.
    if (end < 0) {
      return EMPTY_BYTE_ARRAY;
    }

    long sliceLength = end + endPattern.length - start;
    return segment.asSlice(start, sliceLength).toArray(JAVA_BYTE);
  }

  /**
   * Tsundoku: copies the segment into a heap array block by block (starting small, growing to
   * 1 MiB) and searches the array. Reading one byte at a time through {@code MemorySegment.get} is
   * cheap in isolation but very slow inside the app, where many segment kinds share the call site.
   */
  private static long indexOf(MemorySegment segment, byte[] pattern, long start) {
    if (start < 0) return -1;
    long size = segment.byteSize();
    int plen = pattern.length;
    long limit = size - plen; // last possible match position
    if (start > limit) return -1;
    byte first = pattern[0];
    int block = 4096;
    byte[] buf = new byte[0];
    for (long base = start; base <= limit; ) {
      int len = (int) Math.min((long) block + plen - 1, size - base);
      if (buf.length < len) buf = new byte[len];
      MemorySegment.copy(segment, JAVA_BYTE, base, buf, 0, len);
      int last = (int) Math.min(block - 1L, limit - base);
      for (int i = 0; i <= last; i++) {
        if (buf[i] != first) continue;
        int k = 1;
        while (k < plen && buf[i + k] == pattern[k]) k++;
        if (k == plen) return base + i;
      }
      base += block;
      if (block < (1 << 20)) block <<= 1;
    }
    return -1;
  }

  /**
   * Tsundoku: remembers, per pattern, the last search start and what it found. The first match at
   * or after {@code from} is also the first match at or after any later start up to that match, and
   * "not found from {@code from}" stays true for any later start. Searches move forward through the
   * file, so each pattern is scanned about once in total.
   */
  private static final class Searches {
    private final java.util.IdentityHashMap<byte[], long[]> last = new java.util.IdentityHashMap<>();

    long indexOf(MemorySegment segment, byte[] pattern, long start) {
      if (start < 0) return -1;
      long[] memo = last.get(pattern); // {from, found}
      if (memo != null && memo[0] <= start && (memo[1] < 0 || memo[1] >= start)) {
        return memo[1];
      }
      long found = PdfDocumentXmp.indexOf(segment, pattern, start);
      last.put(pattern, new long[] {start, found});
      return found;
    }
  }

  private static boolean startsWith(byte[] data, byte[] prefix) {
    if (data.length < prefix.length) return false;
    for (int i = 0; i < prefix.length; i++) {
      if (data[i] != prefix[i]) return false;
    }
    return true;
  }

  private static boolean matches(MemorySegment segment, long pos, byte[] pattern) {
    for (int i = 0; i < pattern.length; i++) {
      if (segment.get(JAVA_BYTE, pos + i) != pattern[i]) return false;
    }
    return true;
  }
}
