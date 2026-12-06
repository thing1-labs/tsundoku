package org.booklore.tsundoku.authors;

import java.text.Normalizer;
import java.util.*;
import java.util.stream.Stream;

/**
 * Library authors that look like one person entered more than once (hl-67n.104): "N.K. Jemisin"
 * and "N. K. Jemisin", "Wolfe, Gene", a dropped middle name, a one-letter typo. Each group gets
 * a confidence so the obvious ones can be listed, and combined, first.
 * <p>
 * Pure logic: the caller supplies the authors and the pairs the user said are different people.
 */
public final class AuthorDuplicateFinder {

    public enum Reason {
        /** Both are linked to the same Hardcover author. */
        SAME_HARDCOVER,
        /** Same letters; only punctuation, spacing, accents or case differ. */
        SAME_NAME,
        /** Same words in another order ("Wolfe, Gene"). */
        REORDERED,
        /** Same name apart from "Jr.", "(ed)" and the like. */
        SUFFIX,
        /** Same first name and surname; a middle name or initial added or dropped. */
        MIDDLE_NAME,
        /** A first name on one side, its initial on the other ("P.G." and "Pelham Grenville"). */
        INITIALS,
        /** One or two letters apart. */
        TYPO
    }

    public record Author(long id, String name, long books, String hardcoverId) {
    }

    public record Group(int confidence, Reason reason, List<Author> authors) {
    }

    /** Low id first, so a pair has one spelling. */
    public record Pair(long low, long high) {
        public static Pair of(long a, long b) {
            return a < b ? new Pair(a, b) : new Pair(b, a);
        }
    }

    record Match(int confidence, Reason reason) {
    }

    /**
     * Matches at least this sure join into one group. Weaker matches stay pairs, so a doubtful
     * link never pulls a third author into a group that would otherwise be combined in bulk.
     */
    static final int CHAIN_MIN = 85;

    private static final Set<String> SUFFIXES = Set.of("jr", "sr", "ii", "iii", "iv", "ed", "eds", "editor", "phd", "md");

    private AuthorDuplicateFinder() {
    }

    public static List<Group> find(Collection<Author> authors, Set<Pair> different) {
        Map<Long, Author> byId = new LinkedHashMap<>();
        Map<Long, Name> names = new HashMap<>();
        for (Author a : authors) {
            Name n = Name.of(a.name());
            if (!n.tokens.isEmpty()) {
                byId.put(a.id(), a);
                names.put(a.id(), n);
            }
        }

        List<Edge> edges = new ArrayList<>();
        for (Pair p : candidatePairs(byId.values(), names)) {
            if (different.contains(p)) {
                continue;
            }
            Author a = byId.get(p.low());
            Author b = byId.get(p.high());
            Match m = score(names.get(a.id()), a.hardcoverId(), names.get(b.id()), b.hardcoverId());
            if (m != null) {
                edges.add(new Edge(p, m));
            }
        }
        edges.sort(Comparator.comparingInt((Edge e) -> e.match.confidence).reversed()
                .thenComparingLong(e -> e.pair.low).thenComparingLong(e -> e.pair.high));

        // Strongest edges first: a component's confidence is its weakest joining edge.
        Map<Long, Long> parent = new HashMap<>();
        Map<Long, Match> weakest = new HashMap<>();
        List<Edge> loose = new ArrayList<>();
        for (Edge e : edges) {
            if (e.match.confidence < CHAIN_MIN) {
                loose.add(e);
                continue;
            }
            long ra = root(parent, e.pair.low);
            long rb = root(parent, e.pair.high);
            if (ra == rb) {
                continue;
            }
            Match m = weaker(e.match, weaker(weakest.remove(ra), weakest.remove(rb)));
            parent.put(rb, ra);
            weakest.put(ra, m);
        }

        Map<Long, List<Author>> members = new LinkedHashMap<>();
        for (Long id : List.copyOf(parent.keySet())) {
            members.computeIfAbsent(root(parent, id), k -> new ArrayList<>()).add(byId.get(id));
        }

        List<Group> groups = new ArrayList<>();
        members.forEach((r, list) -> {
            Match m = weakest.get(r);
            groups.add(new Group(m.confidence, m.reason, list.stream().sorted(KEEP_FIRST).toList()));
        });
        // One doubtful pair per two groups: "Pelham Grenville Wodehouse" against the "P.G." group once, not once per spelling.
        Set<Pair> shown = new HashSet<>();
        for (Edge e : loose) {
            long ra = parent.containsKey(e.pair.low) ? root(parent, e.pair.low) : e.pair.low;
            long rb = parent.containsKey(e.pair.high) ? root(parent, e.pair.high) : e.pair.high;
            if (ra == rb || !shown.add(Pair.of(ra, rb))) {
                continue;
            }
            groups.add(new Group(e.match.confidence, e.match.reason,
                    Stream.of(byId.get(e.pair.low), byId.get(e.pair.high)).sorted(KEEP_FIRST).toList()));
        }
        groups.sort(Comparator.comparingInt(Group::confidence).reversed()
                .thenComparing(Comparator.comparingLong((Group g) -> g.authors.stream().mapToLong(Author::books).sum()).reversed())
                .thenComparing(g -> g.authors.getFirst().name(), String.CASE_INSENSITIVE_ORDER));
        return groups;
    }

    /**
     * The author to keep listed first: the one with the most books, then one linked to Hardcover,
     * then a tidy spelling (no "Surname, First", doubled spaces or brackets), then the oldest.
     */
    static final Comparator<Author> KEEP_FIRST = Comparator.comparingLong(Author::books).reversed()
            .thenComparing(a -> a.hardcoverId() == null)
            .thenComparing(a -> !tidy(a.name()))
            .thenComparingLong(Author::id);

    static boolean tidy(String name) {
        String t = name.strip();
        return t.equals(name) && !t.contains(",") && !t.contains("  ") && !t.contains("(");
    }

    static Match score(Name a, String hardcoverA, Name b, String hardcoverB) {
        if (hardcoverA != null && hardcoverB != null) {
            // Linked to different catalogue authors: the links say they are two people.
            return hardcoverA.equals(hardcoverB) ? new Match(100, Reason.SAME_HARDCOVER) : null;
        }
        if (a.compact.equals(b.compact)) {
            return new Match(100, Reason.SAME_NAME);
        }
        if (a.sorted.equals(b.sorted)) {
            return new Match(95, Reason.REORDERED);
        }
        if (!a.core.isEmpty() && a.coreCompact.equals(b.coreCompact)) {
            return new Match(90, Reason.SUFFIX);
        }
        Match given = givenNames(a.core, b.core);
        if (given != null) {
            return given;
        }
        String sa = String.join(" ", a.core);
        String sb = String.join(" ", b.core);
        int longest = Math.max(sa.length(), sb.length());
        int d = levenshtein(sa, sb, 2);
        if (d == 1 && longest >= 8) {
            return new Match(65, Reason.TYPO);
        }
        if (d == 2 && longest >= 12) {
            return new Match(50, Reason.TYPO);
        }
        return null;
    }

    /** Same surname; first names agree, the rest of the shorter list found in order in the longer. */
    private static Match givenNames(List<String> a, List<String> b) {
        if (a.size() < 2 || b.size() < 2 || !a.getLast().equals(b.getLast())) {
            return null;
        }
        List<String> ga = a.subList(0, a.size() - 1);
        List<String> gb = b.subList(0, b.size() - 1);
        List<String> shorter = ga.size() <= gb.size() ? ga : gb;
        List<String> longer = shorter == ga ? gb : ga;
        boolean firstFull = shorter.getFirst().equals(longer.getFirst());
        if (!firstFull && !initialOf(shorter.getFirst(), longer.getFirst())) {
            return null;
        }
        int j = 1;
        int unmatchedWords = 0;
        for (int i = 1; i < shorter.size(); i++) {
            while (j < longer.size() && !sameOrInitial(shorter.get(i), longer.get(j))) {
                unmatchedWords += longer.get(j).length() > 1 ? 1 : 0;
                j++;
            }
            if (j == longer.size()) {
                return null;
            }
            j++;
        }
        for (; j < longer.size(); j++) {
            unmatchedWords += longer.get(j).length() > 1 ? 1 : 0;
        }
        if (firstFull) {
            return new Match(85, Reason.MIDDLE_NAME);
        }
        // "J." against "Jory" is weak by itself; with whole extra names on one side it is weaker still.
        return new Match(unmatchedWords > 0 ? 55 : 70, Reason.INITIALS);
    }

    private static boolean sameOrInitial(String x, String y) {
        return x.equals(y) || initialOf(x, y);
    }

    private static boolean initialOf(String x, String y) {
        return (x.length() == 1 && y.length() > 1 && y.charAt(0) == x.charAt(0))
                || (y.length() == 1 && x.length() > 1 && x.charAt(0) == y.charAt(0));
    }

    /** Only authors sharing a word, a word's start or a Hardcover link are compared, so this stays fast on big libraries. */
    private static Set<Pair> candidatePairs(Collection<Author> authors, Map<Long, Name> names) {
        Map<String, List<Long>> blocks = new HashMap<>();
        for (Author a : authors) {
            Set<String> keys = new HashSet<>();
            for (String w : names.get(a.id()).tokens) {
                if (w.length() > 1) {
                    keys.add("w:" + w);
                }
                // A typo in every word still leaves the start of a longer word alike.
                if (w.length() >= 5) {
                    keys.add("p:" + w.substring(0, 4));
                }
            }
            for (String key : keys) {
                blocks.computeIfAbsent(key, k -> new ArrayList<>()).add(a.id());
            }
            String key = names.get(a.id()).compact;
            blocks.computeIfAbsent("c:" + key, k -> new ArrayList<>()).add(a.id());
            if (a.hardcoverId() != null) {
                blocks.computeIfAbsent("h:" + a.hardcoverId(), k -> new ArrayList<>()).add(a.id());
            }
        }
        Set<Pair> pairs = new HashSet<>();
        for (List<Long> ids : blocks.values()) {
            for (int i = 0; i < ids.size(); i++) {
                for (int j = i + 1; j < ids.size(); j++) {
                    pairs.add(Pair.of(ids.get(i), ids.get(j)));
                }
            }
        }
        return pairs;
    }

    /** Edit distance, or {@code max + 1} as soon as it is known to exceed {@code max}. */
    static int levenshtein(String a, String b, int max) {
        if (Math.abs(a.length() - b.length()) > max) {
            return max + 1;
        }
        int[] prev = new int[b.length() + 1];
        int[] cur = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) {
            prev[j] = j;
        }
        for (int i = 1; i <= a.length(); i++) {
            cur[0] = i;
            int rowMin = cur[0];
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                cur[j] = Math.min(Math.min(prev[j] + 1, cur[j - 1] + 1), prev[j - 1] + cost);
                rowMin = Math.min(rowMin, cur[j]);
            }
            if (rowMin > max) {
                return max + 1;
            }
            int[] t = prev;
            prev = cur;
            cur = t;
        }
        return prev[b.length()];
    }

    private static long root(Map<Long, Long> parent, long id) {
        parent.putIfAbsent(id, id);
        long r = id;
        while (parent.get(r) != r) {
            r = parent.get(r);
        }
        return r;
    }

    private static Match weaker(Match a, Match b) {
        if (a == null) {
            return b;
        }
        if (b == null) {
            return a;
        }
        return b.confidence < a.confidence ? b : a;
    }

    private record Edge(Pair pair, Match match) {
    }

    /** A name taken apart for comparing. */
    static final class Name {
        /** Lower-case words without accents or punctuation; "Surname, First" turned around. */
        final List<String> tokens;
        /** All the words run together, so "J.R.R." and "J. R. R." agree: "jrrtolkien". */
        final String compact;
        final List<String> sorted;
        /** The words without bracketed parts and suffixes such as "jr". */
        final List<String> core;
        final String coreCompact;

        private Name(List<String> tokens, List<String> core) {
            this.tokens = tokens;
            this.compact = String.join("", tokens);
            this.sorted = tokens.stream().sorted().toList();
            this.core = core;
            this.coreCompact = String.join("", core);
        }

        static Name of(String raw) {
            String s = Normalizer.normalize(raw == null ? "" : raw, Normalizer.Form.NFKD)
                    .replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).replace("'", "").replace("’", "");
            String withoutBrackets = s.replaceAll("\\([^)]*\\)|\\[[^]]*]", " ");
            return new Name(words(s), words(withoutBrackets).stream().filter(w -> !SUFFIXES.contains(w)).toList());
        }

        private static List<String> words(String s) {
            String t = s.strip();
            while (t.endsWith(",")) {
                t = t.substring(0, t.length() - 1).strip();
            }
            int comma = t.indexOf(',');
            if (comma > 0 && comma == t.lastIndexOf(',')) {
                String after = t.substring(comma + 1).strip();
                // "Martin, George R.R." turns around; "Martin, Jr." does not.
                if (!SUFFIXES.contains(after.replaceAll("[^a-z]", ""))) {
                    t = after + " " + t.substring(0, comma);
                }
            }
            List<String> out = new ArrayList<>();
            for (String w : t.split("[^\\p{L}\\p{N}]+")) {
                if (!w.isEmpty()) {
                    out.add(w);
                }
            }
            return out;
        }
    }
}
