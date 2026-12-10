package org.booklore.tsundoku.publicdomain;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * LibriVox audiobooks (hl-67n.105.5). Its API matches titles only whole or by their start, so the catalogue is
 * copied here page by page (weekly, a pause between pages) and searched locally by title or author. The MP3s are on
 * the Internet Archive: the item's metadata lists them and names the file server, which is asked directly because
 * the fetcher follows no redirects.
 */
final class LibriVox {

    static final String SOURCE = "librivox";
    static final String API = "https://librivox.org/api/feed/audiobooks";
    static final int PAGE = 500;
    private static final String FIELDS = "{id,title,authors,language,totaltimesecs}";
    private static final Pattern ITEM = Pattern.compile(
            "^https?://(?:www\\.)?archive\\.org/(?:details|compress|download)/([A-Za-z0-9_-][A-Za-z0-9._-]{0,199})(?:[/?]|$)");
    private static final Pattern FILE = Pattern.compile("[A-Za-z0-9._()' ,&-]{1,240}\\.mp3");
    private static final Pattern IA_SERVER = Pattern.compile("[a-z0-9-]{1,63}\\.us\\.archive\\.org");

    /** LibriVox writes languages out ("English"); the page filters by code, as for Gutenberg. */
    private static final Map<String, String> LANGUAGES = Map.ofEntries(
            Map.entry("english", "en"), Map.entry("german", "de"), Map.entry("french", "fr"), Map.entry("spanish", "es"),
            Map.entry("italian", "it"), Map.entry("dutch", "nl"), Map.entry("portuguese", "pt"), Map.entry("russian", "ru"),
            Map.entry("polish", "pl"), Map.entry("swedish", "sv"), Map.entry("danish", "da"), Map.entry("finnish", "fi"),
            Map.entry("latin", "la"), Map.entry("greek", "el"), Map.entry("ancient greek", "grc"), Map.entry("chinese", "zh"),
            Map.entry("japanese", "ja"), Map.entry("hebrew", "he"), Map.entry("hungarian", "hu"), Map.entry("czech", "cs"),
            Map.entry("esperanto", "eo"), Map.entry("norwegian", "no"), Map.entry("tagalog", "tl"), Map.entry("bulgarian", "bg"));

    record Book(String id, String title, String authors, String language, long seconds) {
    }

    /** One audio file of an item, in reading order. */
    record Track(String name, long size) {
    }

    private LibriVox() {
    }

    static String pageUrl(int offset) {
        return API + "?format=json&limit=" + PAGE + "&offset=" + offset + "&fields=" + enc(FIELDS);
    }

    static String bookUrl(String id) {
        return API + "?format=json&id=" + id + "&fields=" + enc("{id,title,authors,language,totaltimesecs,url_iarchive,url_zip_file}");
    }

    static String metadataUrl(String identifier) {
        return "https://archive.org/metadata/" + identifier;
    }

    /** The books on one page; empty at the end ({"error": "Audiobooks could not be found"}). */
    static List<Book> books(ObjectMapper json, byte[] body) {
        List<Book> out = new ArrayList<>();
        for (JsonNode b : json.readTree(body).path("books")) {
            String id = b.path("id").asString("");
            String title = clean(b.path("title").asString(""));
            if (!id.matches("\\d{1,12}") || title.isEmpty()) {
                continue;
            }
            List<String> names = new ArrayList<>();
            for (JsonNode a : b.path("authors")) {
                String n = clean((a.path("first_name").asString("") + " " + a.path("last_name").asString("")));
                if (!n.isEmpty()) {
                    names.add(n);
                }
            }
            out.add(new Book(id, GutenbergCatalog.cut(title, 1000), GutenbergCatalog.cut(String.join(", ", names), 1000),
                    language(b.path("language").asString("")), b.path("totaltimesecs").asLong(0)));
        }
        return out;
    }

    /**
     * The book's Internet Archive item. url_iarchive names it ("archive.org/details/x_librivox"), but many books lack
     * that field and have only url_zip_file ("archive.org/compress/x_librivox/formats=64KBPS MP3&file=..."), which has
     * spaces and is no valid URI, so both are read with a pattern (hl-67n.105.5: every download failed on 12-09).
     */
    static Optional<String> identifier(ObjectMapper json, byte[] body) {
        for (JsonNode b : json.readTree(body).path("books")) {
            for (String field : List.of("url_iarchive", "url_zip_file")) {
                java.util.regex.Matcher m = ITEM.matcher(b.path(field).asString(""));
                if (m.find()) {
                    return Optional.of(m.group(1));
                }
            }
        }
        return Optional.empty();
    }

    static long seconds(ObjectMapper json, byte[] body) {
        for (JsonNode b : json.readTree(body).path("books")) {
            return b.path("totaltimesecs").asLong(0);
        }
        return 0;
    }

    /** The item's file server ("ia800300.us.archive.org"), if the metadata names a plausible one. */
    static Optional<String> server(ObjectMapper json, byte[] metadata) {
        String s = json.readTree(metadata).path("server").asString("").toLowerCase(Locale.ROOT);
        return IA_SERVER.matcher(s).matches() ? Optional.of(s) : Optional.empty();
    }

    static String dir(ObjectMapper json, byte[] metadata) {
        String d = json.readTree(metadata).path("dir").asString("");
        return d.matches("/[0-9]{1,3}/items/[A-Za-z0-9._-]{1,200}") ? d : "";
    }

    /**
     * The MP3s in the chosen quality, in file-name order (LibriVox names them by section). 128kb: the "128Kbps MP3"
     * or "VBR MP3" copies; 64kb: "64Kbps MP3". Names outside a safe pattern are skipped, not trusted as paths.
     */
    static List<Track> tracks(ObjectMapper json, byte[] metadata, String quality) {
        boolean high = "128kb".equals(quality);
        List<Track> kbps128 = new ArrayList<>();
        List<Track> vbr = new ArrayList<>();
        List<Track> kbps64 = new ArrayList<>();
        for (JsonNode f : json.readTree(metadata).path("files")) {
            String name = f.path("name").asString("");
            if (!FILE.matcher(name).matches() || name.contains("..")) {
                continue;
            }
            Track t = new Track(name, f.path("size").asLong(0));
            switch (f.path("format").asString("")) {
                case "128Kbps MP3" -> kbps128.add(t);
                case "VBR MP3" -> vbr.add(t);
                case "64Kbps MP3" -> kbps64.add(t);
                default -> {
                    // covers, text, other formats
                }
            }
        }
        // an item can carry both 128Kbps and VBR copies of each section: one set only
        List<Track> out = new ArrayList<>(high ? (kbps128.isEmpty() ? vbr : kbps128) : kbps64);
        out.sort(Comparator.comparing(Track::name));
        return out;
    }

    /** Bytes per second of audio, for the free-space check before anything is fetched. */
    static long bytesPerSecond(String quality) {
        return "128kb".equals(quality) ? 16_000 : 8_000;
    }

    static String language(String name) {
        String n = name.strip().toLowerCase(Locale.ROOT);
        String code = LANGUAGES.get(n);
        return code != null ? code : GutenbergCatalog.cut(n.isEmpty() ? "?" : n, 32);
    }

    private static String clean(String s) {
        return s.replaceAll("\\s+", " ").strip();
    }

    private static String enc(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }
}
