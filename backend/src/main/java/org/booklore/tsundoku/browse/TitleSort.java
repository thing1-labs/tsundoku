package org.booklore.tsundoku.browse;

import jakarta.persistence.criteria.CriteriaBuilder;
import jakarta.persistence.criteria.Expression;

/**
 * Tsundoku: sort by title as a reader would, ignoring leading punctuation and symbols. Upstream
 * sorts on the raw title, so '"Repent, Harlequin!" Said the Ticktockman' or a title a provider
 * wrapped in quotes came before every A (Jarod, 11-28, hl-67n.33).
 *
 * <p>MariaDB's REGEXP_REPLACE is PCRE2 in UTF mode, so \p{P} and \p{S} cover curly quotes, ¿ and ¡
 * while an accented first letter (É) stays.
 */
public final class TitleSort {

    public static final String LEADING_PUNCTUATION = "^[\\p{P}\\p{S}\\s]+";

    private TitleSort() {
    }

    public static Expression<String> of(CriteriaBuilder cb, Expression<String> title) {
        return cb.function("REGEXP_REPLACE", String.class, title, cb.literal(LEADING_PUNCTUATION), cb.literal(""));
    }
}
