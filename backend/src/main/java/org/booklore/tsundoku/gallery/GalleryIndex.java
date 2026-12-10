package org.booklore.tsundoku.gallery;

import java.util.List;

/**
 * The official list (integrations/index.json). {@code manifest} is a path relative to the index;
 * {@code sha256} is the manifest file's SHA-256, checked before the manifest is even parsed.
 */
public record GalleryIndex(int schema, List<Entry> integrations) {

    public record Entry(String id, String name, String version, String kind, String publisher,
                        String summary, String manifest, String sha256) {
    }
}
