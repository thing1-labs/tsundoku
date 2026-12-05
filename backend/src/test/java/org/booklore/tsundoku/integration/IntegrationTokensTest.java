package org.booklore.tsundoku.integration;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IntegrationTokensTest {

    @Test
    void newTokensAreWellFormedAndDifferent() {
        String a = IntegrationTokens.newToken();
        String b = IntegrationTokens.newToken();
        assertThat(a).startsWith("tsk_").hasSize(47).isNotEqualTo(b);
        assertThat(IntegrationTokens.looksValid(a)).isTrue();
    }

    @Test
    void theHashIsStableHexAndNotTheToken() {
        String token = IntegrationTokens.newToken();
        assertThat(IntegrationTokens.hash(token)).hasSize(64).matches("[0-9a-f]+")
                .isEqualTo(IntegrationTokens.hash(token)).doesNotContain(token.substring(4));
    }

    @Test
    void theHintIsTheLastFourCharacters() {
        assertThat(IntegrationTokens.hint("tsk_abcdefgh")).isEqualTo("efgh");
    }

    @Test
    void malformedTokensAreRejectedWithoutALookup() {
        assertThat(IntegrationTokens.looksValid(null)).isFalse();
        assertThat(IntegrationTokens.looksValid("tsk_short")).isFalse();
        assertThat(IntegrationTokens.looksValid("eyJhbGciOiJIUzI1NiJ9." + "x".repeat(40))).isFalse();
        assertThat(IntegrationTokens.looksValid("tsk_" + "a".repeat(42) + "!")).isFalse();
        assertThat(IntegrationTokens.looksValid("tsk_" + "é".repeat(43))).isFalse();
        assertThat(IntegrationTokens.looksValid("tsk_" + "a-_".repeat(14) + "b")).isTrue();
    }
}
