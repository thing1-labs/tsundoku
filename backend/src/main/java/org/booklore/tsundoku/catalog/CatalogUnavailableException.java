package org.booklore.tsundoku.catalog;

import java.time.Instant;

/**
 * The provider could not answer. Callers show {@link #reason()} to the user (with stale cached
 * data when there is some) instead of failing silently.
 */
public class CatalogUnavailableException extends RuntimeException {

    public enum Reason {
        /** No API key, or the provider is switched off in Settings → Metadata. */
        NOT_CONFIGURED,
        /** The provider refused the key (expired, revoked, or missing a scope). */
        KEY_REJECTED,
        /** The daily request quota is used up; {@link #retryAfter()} says when it resets. */
        QUOTA_EXHAUSTED,
        /** Too many requests in a short time; try again in a moment. */
        RATE_LIMITED,
        /** This user has used their share of lookups for the day; {@link #retryAfter()} says when one frees up. */
        USER_LIMIT,
        /** Network error, timeout, or an error reply we don't recognise. */
        UNAVAILABLE
    }

    private final Reason reason;
    private final Instant retryAfter;

    public CatalogUnavailableException(Reason reason, String message) {
        this(reason, message, null);
    }

    public CatalogUnavailableException(Reason reason, String message, Instant retryAfter) {
        super(message);
        this.reason = reason;
        this.retryAfter = retryAfter;
    }

    public Reason reason() {
        return reason;
    }

    public Instant retryAfter() {
        return retryAfter;
    }
}
