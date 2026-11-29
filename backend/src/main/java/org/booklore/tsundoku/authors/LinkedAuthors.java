package org.booklore.tsundoku.authors;

import org.booklore.tsundoku.discovery.CatalogLinkEntity;
import org.booklore.tsundoku.discovery.CatalogLinkRepository;
import org.springframework.stereotype.Component;

import java.util.*;

/** Which library authors are linked to a Hardcover author (for the "matched" mark on author cards). */
@Component
public class LinkedAuthors {

    private final CatalogLinkRepository links;

    public LinkedAuthors(CatalogLinkRepository links) {
        this.links = links;
    }

    /** Library author id → Hardcover id, for the linked ones among these. */
    public Map<Long, String> hardcoverIds(Collection<Long> authorIds) {
        if (authorIds.isEmpty()) {
            return Map.of();
        }
        Map<Long, String> out = new HashMap<>();
        List<String> keys = authorIds.stream().map(String::valueOf).toList();
        for (int i = 0; i < keys.size(); i += 1000) {
            for (CatalogLinkEntity l : links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.AUTHOR,
                    keys.subList(i, Math.min(keys.size(), i + 1000)))) {
                if (l.getCatalogId() != null) {
                    out.put(Long.valueOf(l.getLocalKey()), l.getCatalogId());
                }
            }
        }
        return out;
    }

    public String hardcoverId(long authorId) {
        return hardcoverIds(List.of(authorId)).get(authorId);
    }
}
