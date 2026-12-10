package org.booklore.tsundoku.publicdomain;

import org.booklore.exception.APIException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.zip.GZIPOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class GutenbergCatalogTest {

    private static byte[] gz(String text) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (GZIPOutputStream z = new GZIPOutputStream(out)) {
            z.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    @Test
    void readsBooksAsTheRealCatalogueWritesThem() throws IOException {
        String csv = """
                Text#,Type,Issued,Title,Language,Authors,Subjects,LoCC,Bookshelves
                1342,Text,1998-06-01,Pride and Prejudice,en,"Austen, Jane, 1775-1817",England -- Fiction; Courtship -- Fiction,PR,Best Books
                2,Text,1972-12-01,"The United States Bill of Rights
                The Ten Original Amendments",en,United States,Civil rights,JK,Politics
                99999,Sound,2005-01-01,An audio file,en,,,,
                36,Text,2004-10-10,"The War of the Worlds",en,"Wells, H. G. (Herbert George), 1866-1946; Smith, John [Illustrator]","Science fiction; ""Martians"" and more",PR,
                """;
        List<GutenbergCatalog.Row> rows = new ArrayList<>();
        int n = GutenbergCatalog.read(new ByteArrayInputStream(gz(csv)), rows::add);
        assertThat(n).isEqualTo(3);
        assertThat(rows.get(0).title()).isEqualTo("Pride and Prejudice");
        assertThat(rows.get(0).authors()).isEqualTo("Jane Austen");
        assertThat(rows.get(0).issued()).hasToString("1998-06-01");
        assertThat(rows.get(1).title()).isEqualTo("The United States Bill of Rights: The Ten Original Amendments");
        assertThat(rows.get(1).authors()).isEqualTo("United States");
        assertThat(rows.get(2).authors()).isEqualTo("H. G. Wells, John Smith");
        assertThat(rows.get(2).subjects()).isEqualTo("Science fiction; \"Martians\" and more");
    }

    @Test
    void refusesSomethingThatIsNotTheCatalogue() {
        assertThatThrownBy(() -> GutenbergCatalog.read(new ByteArrayInputStream(gz("<html>busy</html>\n")), r -> {
        })).isInstanceOf(IOException.class);
    }

    @Test
    void authorsWithEraDatesAndSingleNames() {
        assertThat(GutenbergCatalog.authors("Homer, 751? BCE-651? BCE")).isEqualTo("Homer");
        assertThat(GutenbergCatalog.authors("Twain, Mark, 1835-1910")).isEqualTo("Mark Twain");
        assertThat(GutenbergCatalog.authors("Anonymous")).isEqualTo("Anonymous");
        assertThat(GutenbergCatalog.authors("")).isEmpty();
    }

    @Test
    void fileNamesAreSafeEverywhere() {
        assertThat(PublicDomainService.fileName("Jane Austen", "Pride and Prejudice", "pg1342"))
                .isEqualTo("Jane Austen - Pride and Prejudice (pg1342).epub");
        assertThat(PublicDomainService.fileName("", "../../etc/passwd: a \"title\"?", "pg7"))
                .isEqualTo("etc passwd a title (pg7).epub")
                .doesNotContain("/").doesNotContain("..");
        assertThat(PublicDomainService.fileName("", "The Raven (Poe)", "ws12345")).isEqualTo("The Raven (Poe) (ws12345).epub");
        assertThat(PublicDomainService.fileName(null, "...", "ws1")).isEqualTo("Untitled (ws1).epub");
        assertThat(PublicDomainService.fileName("A", "x".repeat(400), "pg1")).hasSizeLessThan(170);
    }

    @Test
    void refusesWhenTheDiskWouldDropBelowTheReserve(@TempDir Path dir) {
        PublicDomainService.requireRoom(dir.resolve("not/yet/made"), 0);
        assertThatThrownBy(() -> PublicDomainService.requireRoom(dir, 1_000_000))
                .isInstanceOf(APIException.class).hasMessageContaining("nearly full");
    }
}
