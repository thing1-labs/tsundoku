package org.booklore.tsundoku.discovery;

import org.booklore.tsundoku.catalog.Catalog;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;

/**
 * Not a regular test: the before/after list for hl-67n.27. Given a snapshot of a library and of
 * cached Hardcover series pages, it lists every catalogue book whose "owned" answer changes when
 * ownership uses the shared title rule. Run by hand with TSUNDOKU_COMPARE_DIR holding
 * {@code local.json} (LocalBook records) and {@code series.jsonl} (one cached SeriesDetail per
 * line); it writes {@code ownership-changes.md} there.
 */
@EnabledIfEnvironmentVariable(named = "TSUNDOKU_COMPARE_DIR", matches = ".+")
class OwnershipComparisonLiveTest {

    @Test
    void listTheChangedAnswers() throws IOException {
        Path dir = Path.of(System.getenv("TSUNDOKU_COMPARE_DIR"));
        JsonMapper json = JsonMapper.builder().disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES).build();
        List<LocalBook> local = json.readValue(dir.resolve("local.json").toFile(), new TypeReference<>() {
        });
        Map<Long, LocalBook> byId = new HashMap<>();
        local.forEach(b -> byId.put(b.id(), b));
        OwnershipIndex before = new OwnershipIndex(local, false);
        OwnershipIndex after = new OwnershipIndex(local, true);

        List<String> gained = new ArrayList<>();
        List<String> lost = new ArrayList<>();
        int pages = 0;
        int books = 0;
        for (String line : Files.readAllLines(dir.resolve("series.jsonl"))) {
            if (line.isBlank()) {
                continue;
            }
            Catalog.SeriesDetail d = json.readValue(line, Catalog.SeriesDetail.class);
            pages++;
            List<Catalog.Book> page = d.entries().stream().map(Catalog.SeriesEntry::book).toList();
            books += page.size();
            Map<String, OwnershipIndex.Owned> a = before.match(page);
            Map<String, OwnershipIndex.Owned> b = after.match(page);
            for (Catalog.SeriesEntry e : d.entries()) {
                String id = e.book().id();
                Set<Long> was = a.containsKey(id) ? new TreeSet<>(a.get(id).bookIds()) : Set.of();
                Set<Long> now = b.containsKey(id) ? new TreeSet<>(b.get(id).bookIds()) : Set.of();
                if (was.equals(now)) {
                    continue;
                }
                String where = "**" + d.series().name() + "** #" + (e.position() == null ? "–" : fmt(e.position()))
                        + " " + e.book().title() + " (" + id + ")";
                Set<Long> added = new TreeSet<>(now);
                added.removeAll(was);
                Set<Long> removed = new TreeSet<>(was);
                removed.removeAll(now);
                added.forEach(x -> gained.add("- " + where + " ← library " + x + " \"" + byId.get(x).title() + "\""));
                for (Long x : removed) {
                    // which catalogue book the library book went to instead, if any
                    List<String> instead = b.entrySet().stream().filter(o -> o.getValue().bookIds().contains(x))
                            .map(Map.Entry::getKey).toList();
                    lost.add("- " + where + " ✗ library " + x + " \"" + byId.get(x).title() + "\" (now: " + instead + ")");
                }
            }
        }
        StringBuilder out = new StringBuilder("# Ownership: changed answers with the shared title rule (hl-67n.27)\n\n");
        out.append(local.size()).append(" library books, ").append(pages).append(" cached series pages, ")
                .append(books).append(" catalogue books.\n\n");
        out.append("## Newly owned (").append(gained.size()).append(")\n\n");
        gained.forEach(l -> out.append(l).append('\n'));
        out.append("\n## No longer owned (").append(lost.size()).append(")\n\n");
        lost.forEach(l -> out.append(l).append('\n'));
        Files.writeString(dir.resolve("ownership-changes.md"), out.toString());
    }

    private static String fmt(Float f) {
        return f == Math.floor(f) ? String.valueOf(f.intValue()) : String.valueOf(f);
    }
}
