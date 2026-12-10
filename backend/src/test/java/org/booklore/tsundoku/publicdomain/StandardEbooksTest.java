package org.booklore.tsundoku.publicdomain;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StandardEbooksTest {

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    /** Shaped like the public new-releases feed of 12-08 (ids, authors, enclosures), trimmed. */
    private static final String FEED = """
            <?xml version="1.0" encoding="utf-8"?>
            <feed xmlns="http://www.w3.org/2005/Atom" xmlns:media="http://search.yahoo.com/mrss/">
              <id>https://standardebooks.org/feeds/atom/new-releases</id>
              <title>Standard Ebooks - Newest Ebooks</title>
              <entry>
                <id>https://standardebooks.org/ebooks/italo-svevo/confessions-of-zeno/beryl-de-zoete</id>
                <title>Confessions of Zeno</title>
                <author><name>Italo Svevo</name><uri>https://standardebooks.org/ebooks/italo-svevo</uri></author>
                <link href="https://standardebooks.org/ebooks/italo-svevo/confessions-of-zeno/beryl-de-zoete/downloads/italo-svevo_confessions-of-zeno_beryl-de-zoete.epub?source=feed" rel="enclosure" title="Recommended compatible epub" type="application/epub+zip"/>
              </entry>
              <entry>
                <id>https://standardebooks.org/ebooks/a-a-milne/when-we-were-very-young</id>
                <title>When We Were Very Young</title>
                <author><name>A. A. Milne</name></author>
                <author><name>E. H. Shepard</name></author>
              </entry>
              <entry>
                <id>https://example.org/ebooks/elsewhere/book</id>
                <title>Not from Standard Ebooks</title>
              </entry>
              <entry>
                <id>https://standardebooks.org/ebooks/no-title/here</id>
                <title>  </title>
              </entry>
            </feed>
            """;

    @Test
    void entriesKeepStandardEbooksBooksWithTitleAndEveryAuthor() {
        List<StandardEbooks.Entry> e = StandardEbooks.entries(b(FEED));
        assertThat(e).extracting(StandardEbooks.Entry::slug)
                .containsExactly("italo-svevo/confessions-of-zeno/beryl-de-zoete", "a-a-milne/when-we-were-very-young");
        assertThat(e.get(0).title()).isEqualTo("Confessions of Zeno");
        assertThat(e.get(1).authors()).isEqualTo("A. A. Milne, E. H. Shepard");
    }

    @Test
    void downloadUrlIsTheFeedsRecommendedEpub() {
        assertThat(StandardEbooks.epubUrl("italo-svevo/confessions-of-zeno/beryl-de-zoete")).isEqualTo(
                "https://standardebooks.org/ebooks/italo-svevo/confessions-of-zeno/beryl-de-zoete/downloads/"
                        + "italo-svevo_confessions-of-zeno_beryl-de-zoete.epub?source=feed");
    }

    @Test
    void idsTravelWithTildesAndOnlySlugsAreAccepted() {
        String id = StandardEbooks.toId("anton-chekhov/ivanov/constance-garnett");
        assertThat(id).isEqualTo("anton-chekhov~ivanov~constance-garnett");
        assertThat(StandardEbooks.slug(id)).contains("anton-chekhov/ivanov/constance-garnett");
        assertThat(StandardEbooks.slug("../etc~passwd")).isEmpty();
        assertThat(StandardEbooks.slug("single-part")).isEmpty();
        assertThat(StandardEbooks.slug("Upper~Case")).isEmpty();
        assertThat(StandardEbooks.slug("a~b?query=1")).isEmpty();
        assertThat(StandardEbooks.slug("a~" + "b".repeat(250))).isEmpty();
        assertThat(StandardEbooks.slug(null)).isEmpty();
    }

    @Test
    void searchUrlEncodesTheQueryAndCountsPagesFromOne() {
        assertThat(StandardEbooks.searchUrl("war & peace", 0))
                .isEqualTo("https://standardebooks.org/feeds/atom/all?query=war+%26+peace&per-page=50&page=1");
        assertThat(StandardEbooks.searchUrl("", 2)).endsWith("&page=3");
    }

    @Test
    void theLoginIsTheEmailWithAnEmptyPasswordAndOnlyWhenThereIsOne() {
        Map<String, String> h = StandardEbooks.headers("reader@example.org", true);
        assertThat(h).containsEntry("Accept", "application/atom+xml");
        assertThat(h.get("Authorization")).isEqualTo(
                "Basic " + Base64.getEncoder().encodeToString(b("reader@example.org:")));
        assertThat(StandardEbooks.headers(null, false)).doesNotContainKey("Authorization")
                .containsEntry("Accept", "application/epub+zip");
        assertThat(StandardEbooks.email(Map.of("standard_ebooks_email", "  "))).isNull();
        assertThat(StandardEbooks.email(Map.of("standard_ebooks_email", " a@b.org "))).isEqualTo("a@b.org");
        assertThat(StandardEbooks.email(null)).isNull();
    }

    @Test
    void aFeedWithADoctypeIsRefusedNotExpanded() {
        String evil = """
                <?xml version="1.0"?>
                <!DOCTYPE feed [<!ENTITY x SYSTEM "file:///etc/passwd">]>
                <feed xmlns="http://www.w3.org/2005/Atom"><entry>
                  <id>https://standardebooks.org/ebooks/a/b</id><title>&x;</title></entry></feed>
                """;
        assertThatThrownBy(() -> StandardEbooks.entries(b(evil))).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void htmlInsteadOfAFeedIsAnError() {
        assertThatThrownBy(() -> StandardEbooks.entries(b("<html><body>Your download has started</body>")))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void fileNameTagIsShortAndStable() {
        String a = PublicDomainService.shortHash("italo-svevo/confessions-of-zeno/beryl-de-zoete");
        assertThat(a).hasSize(8).isEqualTo(PublicDomainService.shortHash("italo-svevo/confessions-of-zeno/beryl-de-zoete"))
                .isNotEqualTo(PublicDomainService.shortHash("italo-svevo/confessions-of-zeno"));
    }
}
