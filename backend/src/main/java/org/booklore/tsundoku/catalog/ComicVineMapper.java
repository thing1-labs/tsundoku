package org.booklore.tsundoku.catalog;

import tools.jackson.databind.JsonNode;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tsundoku (hl-67n.60): ComicVine volumes and issues as catalogue series and books, for comics
 * Hardcover doesn't list. A ComicVine "volume" is a run (Adventure Time, 2012); its issues are
 * the books, numbered by issue. Ids: {@code comicvine:4050-<n>} for volumes, {@code comicvine:4000-<n>}
 * for issues (ComicVine's own resource prefixes).
 */
public final class ComicVineMapper {

    public static final String PREFIX = "comicvine:";
    private static final Pattern VOLUME_ID = Pattern.compile("comicvine:4050-(\\d{1,12})");
    private static final Pattern NUMBER = Pattern.compile("\\d+(\\.\\d+)?");
    private static final Pattern YEAR = Pattern.compile("^(\\d{4})");

    private ComicVineMapper() {
    }

    public static boolean isComicVine(String catalogId) {
        return catalogId != null && catalogId.startsWith(PREFIX);
    }

    /** The numeric volume id of {@code comicvine:4050-<n>}, if that is what it is. */
    public static OptionalLong volumeId(String catalogId) {
        if (catalogId == null) {
            return OptionalLong.empty();
        }
        Matcher m = VOLUME_ID.matcher(catalogId);
        return m.matches() ? OptionalLong.of(Long.parseLong(m.group(1))) : OptionalLong.empty();
    }

    /**
     * A volume as a series. The publisher and first year stand where an author would: they are
     * what tells the many "Adventure Time" volumes apart when choosing one.
     */
    public static Catalog.Series series(JsonNode v) {
        String publisher = text(v.path("publisher").path("name"));
        String year = text(v.path("start_year"));
        String by = publisher == null ? year : year == null ? publisher : publisher + ", " + year;
        Integer count = v.path("count_of_issues").isNumber() ? v.path("count_of_issues").asInt() : null;
        return new Catalog.Series(PREFIX + "4050-" + v.path("id").asLong(), text(v.path("name")), by, count, count,
                text(v.path("site_detail_url")));
    }

    public static List<Catalog.Series> volumes(JsonNode results) {
        List<Catalog.Series> out = new ArrayList<>();
        for (JsonNode v : results) {
            if (v.path("id").isNumber() && text(v.path("name")) != null) {
                out.add(series(v));
            }
        }
        return out;
    }

    /** A volume and its issues, in issue order; issues without a usable number go last. */
    public static Catalog.SeriesDetail detail(JsonNode volume, List<JsonNode> issues) {
        Catalog.Series s = series(volume);
        List<Catalog.SeriesEntry> entries = new ArrayList<>();
        for (JsonNode i : issues) {
            if (!i.path("id").isNumber()) {
                continue;
            }
            Float position = position(text(i.path("issue_number")));
            entries.add(new Catalog.SeriesEntry(position, issue(i, s, position)));
        }
        entries.sort(Comparator.comparing(Catalog.SeriesEntry::position, Comparator.nullsLast(Comparator.naturalOrder())));
        return new Catalog.SeriesDetail(s, entries);
    }

    static Catalog.Book issue(JsonNode i, Catalog.Series s, Float position) {
        String number = text(i.path("issue_number"));
        String name = text(i.path("name"));
        String title = s.name() + (number == null ? "" : " #" + number) + (name == null ? "" : ": " + name);
        Matcher y = YEAR.matcher(Objects.requireNonNullElse(text(i.path("cover_date")), ""));
        JsonNode image = i.path("image");
        String imageUrl = text(image.path("medium_url")) != null ? text(image.path("medium_url")) : text(image.path("small_url"));
        return new Catalog.Book(PREFIX + "4000-" + i.path("id").asLong(), title, null, null, imageUrl,
                y.find() ? Integer.parseInt(y.group(1)) : null, null, null, List.of(),
                List.of(new Catalog.SeriesRef(s.id(), s.name(), position)), false, null, null, List.of(),
                text(i.path("site_detail_url")));
    }

    /** "18" → 18, "1.5" → 1.5; "1.MU", "½" and the like have no position. */
    static Float position(String issueNumber) {
        if (issueNumber == null || !NUMBER.matcher(issueNumber.trim()).matches()) {
            return null;
        }
        return Float.parseFloat(issueNumber.trim());
    }

    /**
     * The one volume a library series is, or none: exactly one volume of that name with enough
     * issues for the highest number we have. Anything less certain is left to the user.
     */
    public static Optional<Catalog.Series> pick(String localName, Float highestLocalNumber, List<Catalog.Series> volumes) {
        String key = org.booklore.tsundoku.editions.EditionMatcher.normalize(localName);
        if (key.isEmpty()) {
            return Optional.empty();
        }
        List<Catalog.Series> fit = volumes.stream()
                .filter(v -> org.booklore.tsundoku.editions.EditionMatcher.normalize(v.name()).equals(key))
                .filter(v -> highestLocalNumber == null || v.booksCount() == null || v.booksCount() >= highestLocalNumber)
                .toList();
        return fit.size() == 1 ? Optional.of(fit.getFirst()) : Optional.empty();
    }

    private static String text(JsonNode n) {
        if (n == null || n.isMissingNode() || n.isNull()) {
            return null;
        }
        String s = n.asString().trim();
        return s.isEmpty() ? null : s;
    }
}
