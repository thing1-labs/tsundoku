package org.booklore.tsundoku.matching;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Cases from the survey of dev's 499 EPUBs (hl-67n.34, 11-28). */
class FrontMatterTest {

    private static Map<String, FrontMatter.Kind> scan(String text) {
        Map<String, FrontMatter.Kind> found = new LinkedHashMap<>();
        FrontMatter.scan(text, found);
        return found;
    }

    private static FrontMatter.Found found(String text) {
        return new FrontMatter.Found(scan(text).entrySet().stream()
                .map(e -> new FrontMatter.Isbn(e.getKey(), e.getValue())).toList());
    }

    @Test
    void theEbookIsbnIsTheOneLabelledEbook() {
        // A Game of Thrones (Bantam): the first number is the print edition's
        String page = "Copyright © 1996 by George R. R. Martin. ISBN 9780553593716 Ebook ISBN 9780553897845 Maps by Jeffrey L. Ward";

        assertThat(scan(page)).containsExactly(
                Map.entry("9780553593716", FrontMatter.Kind.UNKNOWN), Map.entry("9780553897845", FrontMatter.Kind.EBOOK));
        assertThat(found(page).best()).contains("9780553897845");
    }

    @Test
    void aListAfterOneLabelSaysWhatEachIsInBrackets() {
        // Math with Bad Drawings (Little, Brown)
        String page = "LCCN: 2018930088 ISBNs: 978-0-316-50904-6 (trade paperback), 978-0-316-50902-2 (ebook) E3-20230503";

        assertThat(scan(page)).containsExactly(
                Map.entry("9780316509046", FrontMatter.Kind.PRINT), Map.entry("9780316509022", FrontMatter.Kind.EBOOK));
    }

    @Test
    void labelsBeforeTheNumberCount() {
        // Wild Cards I (Tor) and a Bloomsbury page
        assertThat(found("ISBN 978-0-7653-2615-7 First Edition: November 2010 eISBN 978-1-4299-2645-4 First Tor eBook Edition").best())
                .contains("9781429926454");
        assertThat(scan("ISBN: HB: 978-1-58234-416-4 PB: 978-1-62040-990-9 ePub: 978-1-60819-509-1").values())
                .containsExactly(FrontMatter.Kind.PRINT, FrontMatter.Kind.PRINT, FrontMatter.Kind.EBOOK);
    }

    @Test
    void aBareNumberCountsOnlyOnACopyrightPage() {
        // Open Road prints the number with no label under its copyright notice
        String openRoad = "Copyright © 1980 by Joe Haldeman Cover design by Michel Vrana 978-1-4976-9556-6 This edition published in 2014";

        assertThat(found(openRoad).best()).contains("9781497695566");
        assertThat(scan("Chapter 12. She dialled 978-1-4976-9556-6 and waited.")).isEmpty();
    }

    @Test
    void aZipCodeAndPhoneNumberAreNotAnIsbn() {
        // Stone Bridge Press, in 16 books
        assertThat(scan("Stone Bridge Press, P.O. Box 8208, Berkeley, CA 94707 510-524-8732 • sbp@stonebridge.com. Copyright 2010"))
                .isEmpty();
    }

    @Test
    void aNumberInsideALinkIsNotAnIsbn() {
        assertThat(scan("ISBN references: https://link.springer.com/chapter/10.1007/978-0-8176-4685-1_6#page-2")).isEmpty();
    }

    @Test
    void aBadChecksumIsNotAnIsbn() {
        assertThat(scan("ISBN 978-0-553-59371-7")).isEmpty();
        assertThat(FrontMatter.isbn13("0553103547")).isEqualTo("9780553103540");
        assertThat(FrontMatter.isbn13("155404295X")).isEqualTo("9781554042951");
    }

    @Test
    void noAnswerWhenThePagesDontSayWhichIsTheEbook() {
        assertThat(found("ISBN 978-1-250-38748-6 (hardcover) ISBN 978-1-250-38749-3 (hardcover)").best()).isEmpty();
        assertThat(found("ISBN 9780553593716 ISBN 9781429926454").best()).isEmpty();
        assertThat(found("ISBN 978-1-250-38748-6 (hardcover) ISBN 978-1-4299-2645-4").best()).contains("9781429926454");
    }

    @Test
    void readsTheCopyrightPageAtTheEndOfAnEpub(@TempDir Path dir) throws IOException {
        Path epub = dir.resolve("book.epub");
        Map<String, String> files = new LinkedHashMap<>();
        files.put("META-INF/container.xml", """
                <?xml version="1.0"?>
                <container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
                  <rootfiles><rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/></rootfiles>
                </container>""");
        StringBuilder manifest = new StringBuilder();
        StringBuilder spine = new StringBuilder();
        for (int i = 1; i <= 20; i++) {
            manifest.append("<item id=\"c").append(i).append("\" href=\"Text/c").append(i).append(".xhtml\" media-type=\"application/xhtml+xml\"/>");
            spine.append("<itemref idref=\"c").append(i).append("\"/>");
            files.put("OEBPS/Text/c" + i + ".xhtml", "<html><body><p>Chapter " + i + "</p></body></html>");
        }
        files.put("OEBPS/content.opf", """
                <?xml version="1.0"?>
                <package xmlns="http://www.idpf.org/2007/opf" version="2.0">
                  <manifest>%s</manifest><spine>%s</spine>
                </package>""".formatted(manifest, spine));
        files.put("OEBPS/Text/c20.xhtml", "<html><body><p>Copyright &copy; 2005</p><p>ISBN&#8195;9780553593716</p>"
                + "<p>Ebook ISBN&#8195;9780553897845</p></body></html>");
        try (OutputStream out = Files.newOutputStream(epub); ZipOutputStream zip = new ZipOutputStream(out)) {
            for (Map.Entry<String, String> f : files.entrySet()) {
                zip.putNextEntry(new ZipEntry(f.getKey()));
                zip.write(f.getValue().getBytes(StandardCharsets.UTF_8));
                zip.closeEntry();
            }
        }

        assertThat(FrontMatter.readEpub(epub).best()).contains("9780553897845");
    }

    @Test
    void anUnreadableFileSaysNothing(@TempDir Path dir) throws IOException {
        Path notAZip = Files.writeString(dir.resolve("broken.epub"), "not a zip");

        assertThat(FrontMatter.readEpub(notAZip).isbns()).isEmpty();
        assertThat(FrontMatter.readEpub(dir.resolve("missing.epub")).isbns()).isEmpty();
    }
}
