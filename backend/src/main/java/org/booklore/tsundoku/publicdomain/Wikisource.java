package org.booklore.tsundoku.publicdomain;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * English Wikisource (hl-67n.105.4): searched live through its API (no catalogue kept here), books made into EPUB by
 * Wikisource's own export tool. Only whole works: pages in the main namespace that are not sub-pages ("Work/Chapter").
 * Pages are identified by their numeric page id; the server looks the title up itself, so a client cannot choose it.
 * Disambiguation and versions pages are lists of links, not works: they are left out of search and refused at download
 * (hl-67n.106.1.11: "The Raven (Poe)" is a versions page and downloaded as a list of links).
 */
public final class Wikisource {

    public static final String SOURCE = "wikisource";
    static final String API = "https://en.wikisource.org/w/api.php";
    static final String EXPORT = "https://ws-export.wmcloud.org/";
    static final int PAGE = 50;
    /** What marks a page that only lists other pages: the disambiguation page property or one of these categories. */
    static final String LIST_PAGE_PROPS = "&prop=pageprops%7Ccategories&ppprop=disambiguation&cllimit=max"
            + "&clcategories=" + enc("Category:Versions pages|Category:Disambiguation pages");

    public record Hit(String id, String title) {
    }

    private Wikisource() {
    }

    static String searchUrl(String query, int offset) {
        return API + "?action=query&generator=search&gsrnamespace=0&gsrwhat=text&format=json&formatversion=2"
                + "&gsrlimit=" + PAGE + "&gsroffset=" + Math.max(0, offset) + "&gsrsearch=" + enc(query) + LIST_PAGE_PROPS;
    }

    static String pageUrl(String pageId) {
        return API + "?action=query&format=json&formatversion=2&pageids=" + pageId + LIST_PAGE_PROPS;
    }

    static String epubUrl(String title) {
        return EXPORT + "?lang=en&format=epub-3&page=" + enc(title.replace(' ', '_'));
    }

    /** Hits that are whole works, in the search's order. */
    static List<Hit> hits(ObjectMapper json, byte[] body) {
        List<JsonNode> pages = new ArrayList<>();
        json.readTree(body).path("query").path("pages").forEach(pages::add);
        pages.sort(Comparator.comparingInt(p -> p.path("index").asInt(Integer.MAX_VALUE)));
        List<Hit> out = new ArrayList<>();
        for (JsonNode p : pages) {
            String title = p.path("title").asString("");
            long id = p.path("pageid").asLong(0);
            if (id > 0 && wholeWork(p, title)) {
                out.add(new Hit(Long.toString(id), GutenbergCatalog.cut(title, 1000)));
            }
        }
        return out;
    }

    /** Whether the API has more results after these. */
    static boolean more(ObjectMapper json, byte[] body) {
        return json.readTree(body).path("continue").has("gsroffset");
    }

    /** A main-namespace page that is not a sub-page and not a list of other pages. */
    private static boolean wholeWork(JsonNode page, String title) {
        return page.path("ns").asInt(-1) == 0 && !title.isBlank() && !title.contains("/")
                && !page.path("pageprops").has("disambiguation") && page.path("categories").isEmpty();
    }

    /** The title of a whole work, or empty when the page is missing, elsewhere, a sub-page or a list of other pages. */
    static Optional<String> title(ObjectMapper json, byte[] body) {
        for (JsonNode p : json.readTree(body).path("query").path("pages")) {
            String title = p.path("title").asString("");
            if (!p.has("missing") && !p.has("invalid") && wholeWork(p, title)) {
                return Optional.of(title);
            }
        }
        return Optional.empty();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
