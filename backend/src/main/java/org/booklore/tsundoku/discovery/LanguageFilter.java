package org.booklore.tsundoku.discovery;

import org.booklore.model.dto.BookLoreUser;
import org.booklore.tsundoku.discovery.DiscoveryDtos.BookView;

import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Tsundoku: author and series pages show the books that come in the reader's language (hl-67n.25).
 * Hardcover keeps translations as books of their own, so a page for Dan Simmons lists "La Chute
 * d'Hypérion" next to "The Fall of Hyperion". A book stays when one of its editions is in the
 * language, when nobody recorded a language for it, or when the library has it.
 */
public record LanguageFilter(String language, boolean international) {

    public static final String DEFAULT_LANGUAGE = "en";
    private static final Pattern CODE = Pattern.compile("[a-z]{2,3}");

    /** The page's choice: the request's, else the user's saved one, else English with the filter on. */
    static LanguageFilter of(String requestLanguage, Boolean requestInternational, BookLoreUser user) {
        BookLoreUser.UserSettings s = user == null ? null : user.getUserSettings();
        String language = normalize(requestLanguage);
        if (language == null && s != null) {
            language = normalize(s.getTsundokuLanguage());
        }
        boolean international = requestInternational != null ? requestInternational : s != null && s.isTsundokuInternational();
        return new LanguageFilter(language == null ? DEFAULT_LANGUAGE : language, international);
    }

    /** "en-US", "EN" and "en_GB" are all "en"; anything that isn't a language code is null. */
    public static String normalize(String raw) {
        if (raw == null) {
            return null;
        }
        String code = raw.trim().toLowerCase(Locale.ROOT).split("[-_]", 2)[0];
        return CODE.matcher(code).matches() ? code : null;
    }

    boolean shows(BookView v) {
        if (international || v.owned() != null) {
            return true;
        }
        List<String> langs = v.book().languages();
        return langs.isEmpty() || langs.contains(language);
    }

    List<BookView> apply(List<BookView> views) {
        return views.stream().filter(this::shows).toList();
    }

    /** How many of the books come in each language, most first: the choices for the language picker. */
    static Map<String, Integer> counts(List<BookView> views) {
        Map<String, Integer> counts = new HashMap<>();
        for (BookView v : views) {
            for (String l : v.book().languages()) {
                counts.merge(l, 1, Integer::sum);
            }
        }
        Map<String, Integer> sorted = new LinkedHashMap<>();
        counts.entrySet().stream()
                .sorted(Map.Entry.<String, Integer>comparingByValue().reversed().thenComparing(Map.Entry.comparingByKey()))
                .forEach(e -> sorted.put(e.getKey(), e.getValue()));
        return sorted;
    }
}
