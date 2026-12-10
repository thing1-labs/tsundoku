package org.booklore.tsundoku.publicdomain;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.io.Reader;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.regex.Pattern;
import java.util.zip.GZIPInputStream;

/**
 * Project Gutenberg's weekly catalogue, {@code pg_catalog.csv.gz} (hl-67n.105.4). Columns:
 * Text#, Type, Issued, Title, Language, Authors, Subjects, LoCC, Bookshelves. Only "Text" rows are books.
 */
public final class GutenbergCatalog {

    public static final String SOURCE = "gutenberg";
    public static final String CATALOG_URL = "https://www.gutenberg.org/cache/epub/feeds/pg_catalog.csv.gz";
    /** The EPUB with images; the CDN sometimes refuses big ones, so {@link #plainEpubUrl} is the fallback. */
    public static String epubUrl(String id) {
        return "https://www.gutenberg.org/cache/epub/" + id + "/pg" + id + "-images-3.epub";
    }

    public static String plainEpubUrl(String id) {
        return "https://www.gutenberg.org/cache/epub/" + id + "/pg" + id + ".epub";
    }

    private static final Pattern DIGITS = Pattern.compile("\\d{1,9}");
    private static final Pattern ROLE = Pattern.compile("\\s*\\[[^]]*]\\s*$");
    private static final Pattern FULLER_NAME = Pattern.compile("\\s*\\([^)]*\\)");
    private static final Pattern HAS_DIGIT_OR_ERA = Pattern.compile(".*(\\d|\\bcent\\.|^active\\b|^fl\\.).*");

    public record Row(String id, String title, String authors, String language, String subjects, LocalDate issued) {
    }

    private GutenbergCatalog() {
    }

    /** Reads the gzipped catalogue and hands each book to {@code sink}; returns how many were read. */
    public static int read(InputStream gz, Consumer<Row> sink) throws IOException {
        try (Reader r = new BufferedReader(new InputStreamReader(new GZIPInputStream(gz), StandardCharsets.UTF_8))) {
            Csv csv = new Csv(r);
            List<String> header = csv.next();
            if (header == null || header.size() < 7 || !header.get(0).startsWith("Text#")) {
                throw new IOException("Not Gutenberg's catalogue: unexpected header");
            }
            int n = 0;
            List<String> f;
            while ((f = csv.next()) != null) {
                Row row = row(f);
                if (row != null) {
                    sink.accept(row);
                    n++;
                }
            }
            return n;
        }
    }

    static Row row(List<String> f) {
        if (f.size() < 7 || !"Text".equals(f.get(1)) || !DIGITS.matcher(f.get(0)).matches()) {
            return null;
        }
        String title = f.get(3).replaceAll("\\s*[\\r\\n]+\\s*", ": ").strip();
        if (title.isEmpty()) {
            return null;
        }
        return new Row(f.get(0), cut(title, 1000), cut(authors(f.get(5)), 1000), cut(f.get(4).strip(), 32),
                cut(f.get(6).strip(), 2000), date(f.get(2)));
    }

    /** "Austen, Jane, 1775-1817; Smith, John [Illustrator]" -> "Jane Austen, John Smith". */
    static String authors(String raw) {
        List<String> names = new ArrayList<>();
        for (String part : raw.split(";")) {
            String p = ROLE.matcher(part.strip()).replaceAll("");
            List<String> bits = new ArrayList<>(List.of(p.split(",\\s*")));
            bits.replaceAll(String::strip);
            bits.removeIf(String::isEmpty);
            if (bits.size() > 1 && HAS_DIGIT_OR_ERA.matcher(bits.getLast()).matches()) {
                bits.removeLast();
            }
            String name = switch (bits.size()) {
                case 0 -> "";
                case 1 -> bits.getFirst();
                // "Wells, H. G. (Herbert George)" -> "H. G. Wells"
                case 2 -> FULLER_NAME.matcher(bits.get(1)).replaceAll("").strip() + " " + bits.getFirst();
                default -> String.join(", ", bits);
            };
            if (!name.isBlank()) {
                names.add(name.strip());
            }
        }
        return String.join(", ", names);
    }

    private static LocalDate date(String s) {
        try {
            return s.isBlank() ? null : LocalDate.parse(s.strip());
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    /** RFC 4180: commas, quoted fields with doubled quotes, newlines inside quotes. */
    static final class Csv {
        private final Reader in;
        private boolean done;

        Csv(Reader in) {
            this.in = in;
        }

        List<String> next() throws IOException {
            if (done) {
                return null;
            }
            List<String> fields = new ArrayList<>();
            StringBuilder cur = new StringBuilder();
            boolean quoted = false;
            boolean any = false;
            int c;
            while ((c = in.read()) != -1) {
                any = true;
                if (quoted) {
                    if (c == '"') {
                        in.mark(1);
                        int d = in.read();
                        if (d == '"') {
                            cur.append('"');
                        } else {
                            quoted = false;
                            if (d != -1) {
                                in.reset();
                            }
                        }
                    } else {
                        cur.append((char) c);
                    }
                } else if (c == '"') {
                    quoted = true;
                } else if (c == ',') {
                    fields.add(cur.toString());
                    cur.setLength(0);
                } else if (c == '\n') {
                    fields.add(cur.toString());
                    return fields;
                } else if (c != '\r') {
                    cur.append((char) c);
                }
            }
            done = true;
            if (!any) {
                return null;
            }
            fields.add(cur.toString());
            return fields;
        }
    }
}
