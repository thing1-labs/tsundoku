package org.booklore.tsundoku.pdf;

import org.grimmory.pdfium4j.internal.PdfDocumentXmp;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayOutputStream;
import java.lang.foreign.MemorySegment;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Random;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Tsundoku's faster PdfDocumentXmp must give exactly the same results as pdfium4j 1.3.0's.
 */
class PdfDocumentXmpEquivalenceTest {

    private static final String[] PIECES = {
            "<?xpacket begin=\"\" id=\"W5M0MpCehiHzreSzNTczkc9d\"?>",
            "<?xpacket end=\"w\"?>",
            "<?xpacket end",
            "?>",
            "<x:xmpmeta xmlns:x=\"adobe:ns:meta/\">",
            "</x:xmpmeta>",
            "<rdf:RDF xmlns:rdf=\"http://www.w3.org/1999/02/22-rdf-syntax-ns#\">",
            "</rdf:RDF>",
            "<rdf:Description rdf:about=\"\" xmlns:dc=\"http://purl.org/dc/elements/1.1/\">",
            "<dc:title><rdf:Alt><rdf:li xml:lang=\"x-default\">A Title</rdf:li></rdf:Alt></dc:title>",
            "</rdf:Description>",
            "<", "<?", "<x:", "<rdf", "stream\n", "endstream\n", "%PDF-1.7\n", " ",
            "padding padding padding padding padding padding padding padding ",
    };

    private static byte[] randomPdfLike(Random r) {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        int parts = r.nextInt(60);
        for (int i = 0; i < parts; i++) {
            if (r.nextInt(5) == 0) {
                byte[] noise = new byte[r.nextInt(40)];
                r.nextBytes(noise);
                out.writeBytes(noise);
            } else {
                out.writeBytes(PIECES[r.nextInt(PIECES.length)].getBytes(StandardCharsets.ISO_8859_1));
            }
        }
        return out.toByteArray();
    }

    @Test
    void ourClassIsTheOneLoaded() {
        String location = PdfDocumentXmp.class.getProtectionDomain().getCodeSource().getLocation().toString();
        assertThat(location).doesNotEndWith(".jar");
    }

    @Test
    void sameResultAsPdfium4jOnRandomInput() {
        Random r = new Random(20261113);
        for (int i = 0; i < 20_000; i++) {
            byte[] data = randomPdfLike(r);
            byte[] expected = OriginalPdfDocumentXmp.extractXmpFromSegment(MemorySegment.ofArray(data));
            byte[] actual = PdfDocumentXmp.extractXmpFromSegment(MemorySegment.ofArray(data));
            assertThat(actual).as("case %d", i).isEqualTo(expected);
        }
    }

    @Test
    void sameResultFromFilesIncludingTailWindow(@TempDir Path dir) throws Exception {
        Random r = new Random(7);
        for (int i = 0; i < 40; i++) {
            ByteArrayOutputStream out = new ByteArrayOutputStream();
            // Some files are larger than pdfium4j's 256 KiB tail window, so both code paths run.
            int blocks = 1 + r.nextInt(i % 2 == 0 ? 3 : 400);
            for (int b = 0; b < blocks; b++) {
                out.writeBytes(randomPdfLike(r));
                out.writeBytes(new byte[r.nextInt(2000)]);
            }
            Path file = dir.resolve("f" + i + ".pdf");
            Files.write(file, out.toByteArray());
            assertThat(PdfDocumentXmp.computeFallbackXmp(file, null))
                    .as("file %d", i)
                    .isEqualTo(OriginalPdfDocumentXmp.computeFallbackXmp(file, null));
        }
    }

    @Test
    void manyEmbeddedPacketsStayFast() {
        // Like a comic PDF: an XMP packet in every page image, and no <rdf:RDF ... </rdf:RDF> closing
        // text after the last one, which made pdfium4j rescan to the end of the file at every packet.
        String packet = "<?xpacket begin=\"\"?><x:xmpmeta><rdf:Description about=\"\">x</rdf:Description></x:xmpmeta><?xpacket end=\"w\"?>";
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] image = new byte[64 * 1024];
        for (int i = 0; i < 500; i++) {
            out.writeBytes(image);
            out.writeBytes(packet.getBytes(StandardCharsets.ISO_8859_1));
        }
        byte[] data = out.toByteArray(); // ~32 MB
        long t = System.nanoTime();
        byte[] found = PdfDocumentXmp.extractXmpFromSegment(MemorySegment.ofArray(data));
        double seconds = (System.nanoTime() - t) / 1e9;
        assertThat(found).isNotEmpty();
        assertThat(seconds).as("seconds").isLessThan(10.0);
    }
}
