package org.booklore.tsundoku.matching;

import lombok.extern.slf4j.Slf4j;
import org.booklore.util.SecureXmlUtils;
import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;

/**
 * What a book says about itself on its title and copyright pages (hl-67n.34). File metadata and
 * online sources often name another edition (the hardcover's ISBN in an ebook); the copyright page
 * names the one we hold: "ISBN 9780553593716 Ebook ISBN 9780553897845".
 *
 * <p>Rules from a survey of 499 EPUBs on dev (11-28):
 * <ul>
 * <li>A number counts when it follows "ISBN"/"eISBN" (or a list after one: "ISBNs: X (trade
 * paperback), Y (ebook)"), or is a bare hyphenated 978/979 number on a copyright page (Open Road
 * prints "978-1-4976-0744-6" under the notice). No spaces inside a number: a publisher's zip code
 * and phone number read as an ISBN in 16 books.</li>
 * <li>Pages read: the first and last six of the spine, plus any whose name says title, copyright
 * or imprint (Calibre often puts the copyright page last).</li>
 * <li>Back pages can advertise other books with their ISBNs, so a lookup by this ISBN still has to
 * agree on the title ({@link MatchRefresh#isPlausible}).</li>
 * </ul>
 */
@Slf4j
public final class FrontMatter {

    public enum Kind { EBOOK, PRINT, UNKNOWN }

    public record Isbn(String isbn13, Kind kind) {
    }

    public record Found(List<Isbn> isbns) {
        static final Found NOTHING = new Found(List.of());

        /**
         * The ISBN of the edition in hand: the one labelled ebook, else the only one not labelled
         * print. Empty when the pages don't say which (two unlabelled numbers, or two ebook ones).
         */
        public Optional<String> best() {
            return pick().map(Isbn::isbn13);
        }

        /** As {@link #best()}, with whether the page labelled it the ebook. */
        public Optional<Isbn> pick() {
            List<Isbn> ebook = isbns.stream().filter(i -> i.kind() == Kind.EBOOK).toList();
            if (ebook.size() == 1) {
                return Optional.of(ebook.getFirst());
            }
            if (!ebook.isEmpty()) {
                return Optional.empty();
            }
            List<Isbn> notPrint = isbns.stream().filter(i -> i.kind() != Kind.PRINT).toList();
            return notPrint.size() == 1 ? Optional.of(notPrint.getFirst()) : Optional.empty();
        }

        public boolean mentions(String isbn) {
            String k = isbn13(isbn);
            return k != null && isbns.stream().anyMatch(i -> i.isbn13().equals(k));
        }
    }

    private static final int FIRST_PAGES = 6;
    private static final int LAST_PAGES = 6;
    private static final int MAX_PAGE_BYTES = 200_000;
    private static final int MAX_TOTAL_BYTES = 1_500_000;
    private static final int MAX_OPF_BYTES = 2_000_000;

    private static final Pattern LABEL = Pattern.compile("\\b(?:e-?)?ISBN(?:-1[03])?s?\\b[^0-9]{0,25}", Pattern.CASE_INSENSITIVE);
    private static final Pattern NUMBER = Pattern.compile("(?<![\\w/.-])((?:97[89]-?)?(?:\\d-?){9}[\\dXx])(?![\\w/-])");
    private static final Pattern BARE = Pattern.compile("(?<![\\w/.-])(97[89]-\\d{1,5}-\\d{1,7}-\\d{1,7}-\\d)(?![\\w/-])");
    private static final Pattern COPYRIGHT_PAGE = Pattern.compile("copyright|©|all rights reserved", Pattern.CASE_INSENSITIVE);
    private static final Pattern NAMED_PAGE = Pattern.compile("title|copyright|copy|imprint|colophon|legal|rights", Pattern.CASE_INSENSITIVE);
    private static final Pattern EBOOK_WORDS = Pattern.compile("\\b(e-?book|epub|ebk|digital|electronic|kindle|mobi|e-?isbn|e-?pub)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern PRINT_WORDS = Pattern.compile("\\b(hardcover|hardback|paperback|trade|print|pbk|hbk|hc|hb|pb|mass[- ]market|cloth|audio|audiobook|large print)\\b", Pattern.CASE_INSENSITIVE);
    private static final Pattern AFTER_LABEL = Pattern.compile("^\\s*[(\\[]([^)\\]]{1,40})[)\\]]");
    private static final Pattern LEADING_BRACKET = Pattern.compile("^\\s*[(\\[][^)\\]]{0,40}[)\\]]");
    private static final Pattern TAGS =Pattern.compile("(?s)<(script|style)[^>]*>.*?</\\1>|<[^>]+>");

    private FrontMatter() {
    }

    /** What an EPUB's own pages say; nothing (never an exception) when the file can't be read. */
    public static Found readEpub(Path file) {
        if (file == null) {
            return Found.NOTHING;
        }
        try (ZipFile zip = new ZipFile(file.toFile())) {
            Map<String, Kind> found = new LinkedHashMap<>();
            int budget = MAX_TOTAL_BYTES;
            for (String name : pages(zip)) {
                ZipEntry e = zip.getEntry(name);
                if (e == null || budget <= 0) {
                    continue;
                }
                byte[] raw = read(zip, e, Math.min(MAX_PAGE_BYTES, budget));
                budget -= raw.length;
                scan(text(raw), found);
            }
            List<Isbn> out = new ArrayList<>();
            found.forEach((k, v) -> out.add(new Isbn(k, v)));
            return new Found(out);
        } catch (Exception e) {
            log.debug("Front matter: could not read {}: {}", file, e.toString());
            return Found.NOTHING;
        }
    }

    /** The ISBNs a page's text names, with what each is labelled as. Package-private for tests. */
    static void scan(String t, Map<String, Kind> found) {
        Set<int[]> hits = new LinkedHashSet<>();
        Matcher lab = LABEL.matcher(t);
        while (lab.find()) {
            int from = lab.end();
            Matcher n = NUMBER.matcher(t).region(from, Math.min(t.length(), from + 120));
            n.useTransparentBounds(true);
            while (n.find()) {
                hits.add(new int[]{n.start(1), n.end(1)});
            }
        }
        if (COPYRIGHT_PAGE.matcher(t).find()) {
            Matcher b = BARE.matcher(t);
            while (b.find()) {
                hits.add(new int[]{b.start(1), b.end(1)});
            }
        }
        List<int[]> sorted = new ArrayList<>(hits);
        sorted.sort((x, y) -> Integer.compare(x[0], y[0]));
        int previousEnd = 0;
        Set<Integer> seen = new LinkedHashSet<>();
        for (int[] h : sorted) {
            if (!seen.add(h[0])) {
                continue;
            }
            String k = isbn13(t.substring(h[0], h[1]));
            if (k != null) {
                Kind kind = kind(t, h[0], h[1], previousEnd);
                Kind had = found.get(k);
                if (had == null || had == Kind.UNKNOWN) {
                    found.put(k, kind);
                }
            }
            previousEnd = h[1];
        }
    }

    /**
     * "978-0-316-50902-2 (ebook)" says it after the number; "Ebook ISBN 9780553897845" and "ePub:
     * 978..." before it, but only since the previous number ("ISBN X Ebook ISBN Y": X is not the ebook).
     */
    private static Kind kind(String t, int start, int end, int previousEnd) {
        Matcher after = AFTER_LABEL.matcher(t.substring(end, Math.min(t.length(), end + 45)));
        if (after.find()) {
            Kind k = kindOf(after.group(1));
            if (k != Kind.UNKNOWN) {
                return k;
            }
        }
        String before = t.substring(Math.max(previousEnd, start - 30), start);
        // "X (hardcover) ISBN Y": the bracket belongs to X
        return kindOf(previousEnd > 0 ? LEADING_BRACKET.matcher(before).replaceFirst("") : before);
    }

    private static Kind kindOf(String words) {
        if (EBOOK_WORDS.matcher(words).find()) {
            return Kind.EBOOK;
        }
        return PRINT_WORDS.matcher(words).find() ? Kind.PRINT : Kind.UNKNOWN;
    }

    /** The ISBN-13 for a checksum-valid ISBN-10 or -13 (hyphens allowed), else null. */
    public static String isbn13(String raw) {
        if (raw == null) {
            return null;
        }
        String d = raw.replace("-", "").trim().toUpperCase(Locale.ROOT);
        if (d.length() == 13 && d.chars().allMatch(Character::isDigit)) {
            return check13(d.substring(0, 12)) == d.charAt(12) - '0' ? d : null;
        }
        if (d.length() == 10 && d.substring(0, 9).chars().allMatch(Character::isDigit)
                && (Character.isDigit(d.charAt(9)) || d.charAt(9) == 'X')) {
            int s = 0;
            for (int i = 0; i < 9; i++) {
                s += (10 - i) * (d.charAt(i) - '0');
            }
            int c = (11 - s % 11) % 11;
            char expected = c == 10 ? 'X' : (char) ('0' + c);
            if (expected != d.charAt(9)) {
                return null;
            }
            String b = "978" + d.substring(0, 9);
            return b + check13(b);
        }
        return null;
    }

    private static int check13(String twelve) {
        int s = 0;
        for (int i = 0; i < 12; i++) {
            s += (twelve.charAt(i) - '0') * (i % 2 == 0 ? 1 : 3);
        }
        return (10 - s % 10) % 10;
    }

    /** The spine pages worth reading, as zip entry names, in reading order. */
    private static List<String> pages(ZipFile zip) throws Exception {
        String opfPath = rootfile(zip);
        if (opfPath == null) {
            return List.of();
        }
        ZipEntry opfEntry = zip.getEntry(opfPath);
        if (opfEntry == null) {
            return List.of();
        }
        Document opf = parse(read(zip, opfEntry, MAX_OPF_BYTES));
        String base = opfPath.contains("/") ? opfPath.substring(0, opfPath.lastIndexOf('/') + 1) : "";
        Map<String, String> manifest = new HashMap<>();
        NodeList items = opf.getElementsByTagNameNS("*", "item");
        for (int i = 0; i < items.getLength(); i++) {
            Element e = (Element) items.item(i);
            manifest.put(e.getAttribute("id"), e.getAttribute("href"));
        }
        List<String> spine = new ArrayList<>();
        NodeList refs = opf.getElementsByTagNameNS("*", "itemref");
        for (int i = 0; i < refs.getLength(); i++) {
            String href = manifest.get(((Element) refs.item(i)).getAttribute("idref"));
            if (href != null && !href.isBlank()) {
                spine.add(resolve(base, href));
            }
        }
        LinkedHashSet<String> picks = new LinkedHashSet<>(spine.subList(0, Math.min(FIRST_PAGES, spine.size())));
        picks.addAll(spine.subList(Math.max(0, spine.size() - LAST_PAGES), spine.size()));
        spine.stream().filter(p -> NAMED_PAGE.matcher(p.substring(p.lastIndexOf('/') + 1)).find()).forEach(picks::add);
        return new ArrayList<>(picks);
    }

    private static String rootfile(ZipFile zip) throws Exception {
        ZipEntry c = zip.getEntry("META-INF/container.xml");
        if (c == null) {
            return null;
        }
        NodeList roots = parse(read(zip, c, 100_000)).getElementsByTagNameNS("*", "rootfile");
        return roots.getLength() == 0 ? null : ((Element) roots.item(0)).getAttribute("full-path");
    }

    private static String resolve(String base, String href) {
        String h = URLDecoder.decode(href.split("#", 2)[0].replace("+", "%2B"), StandardCharsets.UTF_8);
        Path p = Path.of("/" + base + h).normalize();
        return p.toString().substring(1).replace('\\', '/');
    }

    private static Document parse(byte[] xml) throws Exception {
        return SecureXmlUtils.createSecureDocumentBuilder(true).parse(new ByteArrayInputStream(xml));
    }

    private static byte[] read(ZipFile zip, ZipEntry e, int max) throws IOException {
        try (InputStream in = zip.getInputStream(e)) {
            return in.readNBytes(max);
        }
    }

    private static String text(byte[] raw) {
        String t = TAGS.matcher(new String(raw, StandardCharsets.UTF_8)).replaceAll(" ");
        t = org.apache.commons.text.StringEscapeUtils.unescapeHtml4(t);
        return t.replaceAll("\\s+", " ");
    }
}
