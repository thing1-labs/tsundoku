package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.discovery.DiscoveryDtos.BookView;
import org.booklore.tsundoku.wants.WantDtos.OwnedView;
import org.booklore.tsundoku.matching.MatchCheck;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.function.BiFunction;
import java.util.function.Function;

/**
 * The catalogue sometimes lists one book several times at the same place in a series: unmerged
 * duplicates and translations ("The Jennifer Morgue" with 399 readers, again with 11, and
 * "Дженнифер Морг" with none, all at Laundry Files #2). Those fold into the most-read record, so
 * a series shows each book once. Two real books sharing a number both stay.
 */
final class SamePosition {

    /** A record this small next to the main one is a stray duplicate, not another book. */
    private static final int STRAY_RATIO = 10;
    private static final int MIN_READERS_TO_JUDGE = 10;
    /** Under 1% of the book's readers: a translation even with no title word in common. */
    private static final int TRANSLATION_RATIO = 100;

    private SamePosition() {
    }

    /**
     * Folds duplicates among entries with the same (non-null) position, wherever they sit in the
     * list. Order is kept; the surviving entry takes the place of the first of its group and
     * carries the ownership of the ones folded into it. Entries someone has asked for stay visible.
     */
    static <T> List<T> collapse(List<T> items, Function<T, Float> position, Function<T, BookView> view,
                                BiFunction<T, BookView, T> withView) {
        List<List<Integer>> groups = new ArrayList<>();
        Map<Float, List<Integer>> byPosition = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            Float p = position.apply(items.get(i));
            if (p != null) {
                byPosition.computeIfAbsent(p, k -> new ArrayList<>()).add(i);
            }
        }
        byPosition.values().stream().filter(g -> g.size() > 1).forEach(groups::add);
        if (groups.isEmpty()) {
            return items;
        }
        List<T> out = new ArrayList<>(items);
        Set<Integer> dropped = new HashSet<>();
        for (List<Integer> group : groups) {
            int main = group.getFirst();
            for (int i : group) {
                if (readers(view.apply(items.get(i))) > readers(view.apply(items.get(main)))) {
                    main = i;
                }
            }
            BookView mainView = view.apply(items.get(main));
            List<BookView> folded = new ArrayList<>();
            for (int i : group) {
                if (i != main && isDuplicate(mainView, view.apply(items.get(i)))) {
                    folded.add(view.apply(items.get(i)));
                    dropped.add(i);
                }
            }
            if (folded.isEmpty()) {
                continue;
            }
            T merged = withView.apply(items.get(main), withOwnership(mainView, folded));
            // the survivor sits where the group's first entry was
            int first = group.getFirst();
            if (first != main) {
                dropped.add(main);
                dropped.remove(first);
            }
            out.set(first, merged);
        }
        List<T> kept = new ArrayList<>(out.size());
        for (int i = 0; i < out.size(); i++) {
            if (!dropped.contains(i)) {
                kept.add(out.get(i));
            }
        }
        return kept;
    }

    /**
     * Translations that split one book into volumes sit at made-up decimals next to it: "Endymion 1"
     * at Hyperion Cantos #3.1 and "La Chute d'Hypérion 2" at #2.2. One folds into the book at the
     * whole number when it is a stray by readers and shares a title word with it, or, with no word
     * in common ("Le trône de fer" at A Song of Ice and Fire #1.1), when it has under 1% of the
     * book's readers. A real novella at a decimal ("Orphans of the Helix" at #4.5, "Equoid" at #2.9,
     * "Down on the Farm" at #2.5 with 3.5%) has its own title and readers.
     * <p>
     * An entry with no number folds into a book it shares a title word with when it has under 1% of
     * its readers ("A Storm of Swords: Steel and Snow", 5 next to 5,819; a real extra like Cradle's
     * has far more), and a translation that matches nothing ("Buz ve Ateşin Dünyası",
     * 4 readers next to 11,204) is left out unless the library has it or someone asked for it.
     */
    static <T> List<T> foldSplitVolumes(List<T> items, Function<T, Float> position, Function<T, BookView> view,
                                        BiFunction<T, BookView, T> withView) {
        Map<Float, Integer> whole = new LinkedHashMap<>();
        for (int i = 0; i < items.size(); i++) {
            Float p = position.apply(items.get(i));
            if (p != null && p == Math.floor(p)) {
                whole.merge(p, i, (a, b) -> readers(view.apply(items.get(b))) > readers(view.apply(items.get(a))) ? b : a);
            }
        }
        Map<Integer, List<BookView>> foldedInto = new LinkedHashMap<>();
        Set<Integer> dropped = new HashSet<>();
        int mostRead = whole.values().stream().mapToInt(i -> readers(view.apply(items.get(i)))).max().orElse(0);
        for (int i = 0; i < items.size(); i++) {
            Float p = position.apply(items.get(i));
            BookView part = view.apply(items.get(i));
            if (p != null && p == Math.floor(p)) {
                continue;
            }
            if (p == null) {
                Integer main = whole.values().stream()
                        .filter(w -> isStray(view.apply(items.get(w)), part, TRANSLATION_RATIO)
                                && sharesATitleWord(view.apply(items.get(w)).book().title(), part.book().title()))
                        .findFirst().orElse(null);
                if (main != null) {
                    foldedInto.computeIfAbsent(main, k -> new ArrayList<>()).add(part);
                    dropped.add(i);
                } else if (part.owned() == null && mostRead >= MIN_READERS_TO_JUDGE
                        && readers(part) * TRANSLATION_RATIO <= mostRead && isStray(null, part, 1)) {
                    dropped.add(i); // nothing to fold into, and nobody here has it or asked for it
                }
                continue;
            }
            Integer main = whole.get((float) Math.floor(p));
            if (main != null && isSplitVolume(view.apply(items.get(main)), part)) {
                foldedInto.computeIfAbsent(main, k -> new ArrayList<>()).add(part);
                dropped.add(i);
            }
        }
        if (dropped.isEmpty()) {
            return items;
        }
        List<T> kept = new ArrayList<>(items.size() - dropped.size());
        for (int i = 0; i < items.size(); i++) {
            if (dropped.contains(i)) {
                continue;
            }
            List<BookView> folded = foldedInto.get(i);
            kept.add(folded == null ? items.get(i)
                    : withView.apply(items.get(i), withOwnership(view.apply(items.get(i)), folded)));
        }
        return kept;
    }

    static boolean isSplitVolume(BookView main, BookView part) {
        return isStray(main, part, TRANSLATION_RATIO)
                || (isStray(main, part, STRAY_RATIO) && sharesATitleWord(main.book().title(), part.book().title()));
    }

    /** part has at most 1/ratio of main's readers, and nobody asked for it (main null: only the asking). */
    private static boolean isStray(BookView main, BookView part, int ratio) {
        if (part.want() != null || part.openRequests() > 0) {
            return false;
        }
        if (main == null) {
            return true;
        }
        int mainReaders = readers(main);
        return mainReaders >= MIN_READERS_TO_JUDGE && readers(part) * ratio <= mainReaders;
    }

    private static final Set<String> COMMON_WORDS = Set.of("the", "and", "with", "from", "into", "book", "part",
            "volume", "tome", "band", "libro", "livre", "teil", "deel", "della", "dans", "pour");

    static boolean sharesATitleWord(String a, String b) {
        Set<String> x = titleWords(a);
        return titleWords(b).stream().anyMatch(x::contains);
    }

    private static Set<String> titleWords(String title) {
        Set<String> out = new HashSet<>();
        if (title == null) {
            return out;
        }
        String folded = java.text.Normalizer.normalize(title, java.text.Normalizer.Form.NFKD)
                .replaceAll("\\p{M}", "").toLowerCase(java.util.Locale.ROOT);
        for (String w : folded.split("[^\\p{L}\\p{N}]+")) {
            if (w.length() >= 4 && !COMMON_WORDS.contains(w)) {
                out.add(w);
            }
        }
        return out;
    }

    static boolean isDuplicate(BookView main, BookView other) {
        if (other.want() != null || other.openRequests() > 0) {
            return false; // someone asked for exactly this one; keep it in sight
        }
        if (sameTitle(main, other)) {
            return true;
        }
        int mainReaders = readers(main);
        return mainReaders >= MIN_READERS_TO_JUDGE && readers(other) * STRAY_RATIO <= mainReaders;
    }

    private static boolean sameTitle(BookView a, BookView b) {
        String x = a.book().title();
        String y = b.book().title();
        if (x == null || y == null || x.isBlank() || y.isBlank()) {
            return false;
        }
        return MatchCheck.titlesAgree(x, y, b.book().subtitle()) && MatchCheck.titlesAgree(y, x, a.book().subtitle());
    }

    private static int readers(BookView v) {
        return v.book().usersCount() == null ? 0 : v.book().usersCount();
    }

    private static BookView withOwnership(BookView main, List<BookView> folded) {
        Set<Long> ids = new LinkedHashSet<>();
        Set<String> formats = new LinkedHashSet<>();
        for (BookView v : concat(main, folded)) {
            if (v.owned() != null) {
                ids.addAll(v.owned().bookIds());
                formats.addAll(v.owned().formats());
            }
        }
        if (ids.isEmpty() || (main.owned() != null && Objects.equals(new ArrayList<>(ids), main.owned().bookIds()))) {
            return main;
        }
        return new BookView(main.book(), new OwnedView(new ArrayList<>(ids), formats), main.want(), main.openRequests());
    }

    private static List<BookView> concat(BookView first, List<BookView> rest) {
        List<BookView> all = new ArrayList<>(rest.size() + 1);
        all.add(first);
        all.addAll(rest);
        return all;
    }
}
