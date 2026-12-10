package org.booklore.tsundoku.audio;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** hl-67n.103.8: A Christmas Carol, Stave 2, 21,288,071 bytes at 64 kb/s, reported as 1:28:41. */
class AudioLengthTest {

    @Test
    void aDoubledMpeg2LengthFallsBackToSizeAndBitrate() {
        assertThat(AudioLength.checked(5321, 21_288_071L, 64)).isCloseTo(2661.0, within(1.0));
    }

    @Test
    void aPlausibleLengthIsKept() {
        assertThat(AudioLength.checked(2679, 21_441_056L, 64)).isEqualTo(2679);
    }

    @Test
    void otherDisagreementsKeepTheReportedLength() {
        assertThat(AudioLength.checked(3600, 1000, 128)).isEqualTo(3600);
    }

    @Test
    void withoutSizeOrBitrateTheReportedLengthStands() {
        assertThat(AudioLength.checked(100, 0, 64)).isEqualTo(100);
        assertThat(AudioLength.checked(100, 1000, 0)).isEqualTo(100);
    }
}
