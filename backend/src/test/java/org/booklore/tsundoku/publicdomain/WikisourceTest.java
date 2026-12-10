package org.booklore.tsundoku.publicdomain;

import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.json.JsonMapper;

import java.nio.charset.StandardCharsets;

import static org.assertj.core.api.Assertions.assertThat;

class WikisourceTest {

    private final ObjectMapper json = JsonMapper.builder().build();

    private static byte[] b(String s) {
        return s.getBytes(StandardCharsets.UTF_8);
    }

    @Test
    void searchKeepsWholeWorksInTheMainNamespaceInSearchOrder() {
        byte[] body = b("""
                {"continue":{"gsroffset":50,"continue":"gsroffset||"},"query":{"pages":[
                  {"ns":0,"title":"The Raven; with literary and historical commentary","pageid":126,"index":5},
                  {"ns":0,"title":"The Raven and Other Poems","pageid":127,"index":2},
                  {"ns":0,"title":"The Riverside song book/The Raven","pageid":124,"index":3},
                  {"ns":104,"title":"Page:Raven.djvu/3","pageid":125,"index":4}]}}""");
        assertThat(Wikisource.hits(json, body)).extracting(Wikisource.Hit::id).containsExactly("127", "126");
        assertThat(Wikisource.more(json, body)).isTrue();
        assertThat(Wikisource.more(json, b("{\"query\":{\"pages\":[]}}"))).isFalse();
    }

    @Test
    void disambiguationAndVersionsPagesAreNotWorks() {
        // As Wikisource answered on 12-10 for "The Raven" (hl-67n.106.1.11).
        byte[] body = b("""
                {"query":{"pages":[
                  {"pageid":4031,"ns":0,"title":"The Raven","index":1,"pageprops":{"disambiguation":""}},
                  {"pageid":86979,"ns":0,"title":"The Raven (Poe)","index":2,"categories":[{"ns":14,"title":"Category:Versions pages"}]},
                  {"pageid":86978,"ns":0,"title":"The Raven and Other Poems","index":5}]}}""");
        assertThat(Wikisource.hits(json, body)).extracting(Wikisource.Hit::id).containsExactly("86978");
        assertThat(Wikisource.title(json, b("""
                {"query":{"pages":[{"pageid":86979,"ns":0,"title":"The Raven (Poe)",
                  "categories":[{"ns":14,"title":"Category:Versions pages"}]}]}}"""))).isEmpty();
        assertThat(Wikisource.title(json, b("""
                {"query":{"pages":[{"pageid":4031,"ns":0,"title":"The Raven","pageprops":{"disambiguation":""}}]}}"""))).isEmpty();
    }

    @Test
    void aPageIdOnlyGivesATitleForAWholeWork() {
        assertThat(Wikisource.title(json, b("{\"query\":{\"pages\":[{\"pageid\":123,\"ns\":0,\"title\":\"The Raven (Poe)\"}]}}")))
                .contains("The Raven (Poe)");
        assertThat(Wikisource.title(json, b("{\"query\":{\"pages\":[{\"pageid\":9,\"missing\":true}]}}"))).isEmpty();
        assertThat(Wikisource.title(json, b("{\"query\":{\"pages\":[{\"pageid\":125,\"ns\":104,\"title\":\"Page:Raven.djvu/3\"}]}}"))).isEmpty();
        assertThat(Wikisource.title(json, b("{\"query\":{\"pages\":[{\"pageid\":124,\"ns\":0,\"title\":\"A/B\"}]}}"))).isEmpty();
    }

    @Test
    void urlsAreEncodedAndStayOnTheDeclaredHosts() {
        assertThat(Wikisource.epubUrl("The Raven (Poe)"))
                .isEqualTo("https://ws-export.wmcloud.org/?lang=en&format=epub-3&page=The_Raven_%28Poe%29");
        assertThat(Wikisource.searchUrl("a&b=c", 50)).startsWith("https://en.wikisource.org/w/api.php?")
                .contains("gsrsearch=a%26b%3Dc").contains("gsroffset=50").contains("ppprop=disambiguation");
        assertThat(Wikisource.pageUrl("123")).contains("pageids=123&").contains("Versions+pages");
    }
}
