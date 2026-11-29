package org.booklore.tsundoku.catalog;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class HardcoverLimitsTest {

    private final HardcoverLimits limits = new HardcoverLimits();

    @Test
    void theSameKeyAlwaysGetsTheSameLimiter() {
        assertThat(limits.forKey("abc123")).isSameAs(limits.forKey("abc123"));
    }

    /** Upstream sends the stored key as it is; our client strips a pasted "Bearer " first. */
    @Test
    void aKeyPastedWithBearerOrSpacesIsStillTheSameKey() {
        assertThat(limits.forKey("Bearer abc123")).isSameAs(limits.forKey("abc123"));
        assertThat(limits.forKey("  abc123 ")).isSameAs(limits.forKey("abc123"));
        assertThat(limits.forKey("bearer  abc123")).isSameAs(limits.forKey("abc123"));
    }

    @Test
    void differentKeysGetDifferentLimiters() {
        assertThat(limits.forKey("abc123")).isNotSameAs(limits.forKey("abc124"));
    }
}
