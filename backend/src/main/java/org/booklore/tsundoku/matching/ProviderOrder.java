package org.booklore.tsundoku.matching;

import org.booklore.model.dto.request.MetadataRefreshOptions;
import org.booklore.model.dto.request.MetadataRefreshOptions.FieldOptions;
import org.booklore.model.dto.request.MetadataRefreshOptions.FieldProvider;
import org.booklore.model.enums.BookFileType;
import org.booklore.model.enums.MetadataProvider;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/**
 * Tsundoku: which metadata source a refresh asks first depends on the book's format (Jarod, 11-28,
 * hl-67n.33). Audible is almost always the best source for an audiobook, and Amazon is far better
 * than the rest for other books, so for each field that has sources configured the preferred one
 * (when enabled) goes first and the configured order follows. Fields with no source configured stay
 * that way.
 *
 * <p>Upstream's refresh uses one per-field order for every book, and its default is Goodreads then
 * Google: enabling Amazon or Audible as sources did not make the refresh ask them.
 */
public final class ProviderOrder {

    private ProviderOrder() {
    }

    /** The source to ask first for a book whose main file is {@code type}, or null when there is no preference. */
    public static MetadataProvider preferredFor(BookFileType type) {
        if (type == null) {
            return null;
        }
        return type == BookFileType.AUDIOBOOK ? MetadataProvider.Audible : MetadataProvider.Amazon;
    }

    /**
     * The options with this book's preferred source first in every configured field; the same
     * options when there is no preference or it is disabled.
     */
    public static MetadataRefreshOptions forBook(MetadataRefreshOptions options, BookFileType type, Predicate<MetadataProvider> enabled) {
        MetadataProvider preferred = preferredFor(type);
        if (options == null || options.getFieldOptions() == null || preferred == null || !enabled.test(preferred)) {
            return options;
        }
        return MetadataRefreshOptions.builder()
                .libraryId(options.getLibraryId())
                .refreshCovers(options.isRefreshCovers())
                .mergeCategories(options.isMergeCategories())
                .reviewBeforeApply(options.getReviewBeforeApply())
                .replaceMode(options.getReplaceMode())
                .fieldOptions(withFirst(options.getFieldOptions(), preferred))
                .enabledFields(options.getEnabledFields())
                .build();
    }

    static FieldOptions withFirst(FieldOptions source, MetadataProvider preferred) {
        FieldOptions copy = new FieldOptions();
        for (Field f : FieldOptions.class.getDeclaredFields()) {
            if (Modifier.isStatic(f.getModifiers()) || f.getType() != FieldProvider.class) {
                continue;
            }
            try {
                f.setAccessible(true);
                f.set(copy, withFirst((FieldProvider) f.get(source), preferred));
            } catch (IllegalAccessException e) {
                throw new IllegalStateException("Cannot copy metadata field option " + f.getName(), e);
            }
        }
        return copy;
    }

    /** {@code preferred} first, then the configured sources in order, without repeats, at most four. */
    static FieldProvider withFirst(FieldProvider configured, MetadataProvider preferred) {
        if (configured == null) {
            return null;
        }
        List<MetadataProvider> order = new ArrayList<>();
        for (MetadataProvider p : new MetadataProvider[]{configured.getP1(), configured.getP2(), configured.getP3(), configured.getP4()}) {
            if (p != null && !order.contains(p)) {
                order.add(p);
            }
        }
        if (order.isEmpty()) {
            return configured; // no source configured for this field: leave it off
        }
        order.remove(preferred);
        order.addFirst(preferred);
        return FieldProvider.builder()
                .p1(order.get(0))
                .p2(order.size() > 1 ? order.get(1) : null)
                .p3(order.size() > 2 ? order.get(2) : null)
                .p4(order.size() > 3 ? order.get(3) : null)
                .build();
    }
}
