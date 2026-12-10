package org.booklore.tsundoku.audio;

import org.jaudiotagger.audio.AudioHeader;

import java.io.File;

/**
 * Track length with a sanity check against file size and bitrate.
 *
 * <p>jaudiotagger reports twice the real length for some MPEG-2 Layer III files (22.05 kHz,
 * LibriVox's 64 kb/s files): it counts 1152 samples per frame where MPEG-2 has 576. The
 * Tracks panel then showed 1:28:41 for a 44-minute file (hl-67n.103.8). Size × 8 / bitrate is
 * exact for constant-bitrate files and close for variable ones. Only that bug's signature, a
 * reported length about twice the estimate, is corrected; any other disagreement (odd headers,
 * tags or cover art inflating the size) keeps the reported length. Header fields that are
 * missing or throw leave the reported length as it is.
 */
public final class AudioLength {

    private static final double DOUBLED_LOW = 1.8;
    private static final double DOUBLED_HIGH = 2.2;

    private AudioLength() {
    }

    public static double seconds(AudioHeader header, File file) {
        double reported = header.getPreciseTrackLength();
        long kbps;
        try {
            kbps = header.getBitRateAsNumber();
        } catch (RuntimeException e) {
            return reported;
        }
        long size = file != null ? file.length() : 0L;
        return checked(reported, size, kbps);
    }

    static double checked(double reportedSeconds, long fileSizeBytes, long bitrateKbps) {
        if (fileSizeBytes <= 0 || bitrateKbps <= 0) {
            return reportedSeconds;
        }
        double estimated = fileSizeBytes * 8.0 / (bitrateKbps * 1000.0);
        if (reportedSeconds <= 0 || estimated <= 0) {
            return reportedSeconds;
        }
        double ratio = reportedSeconds / estimated;
        return ratio >= DOUBLED_LOW && ratio <= DOUBLED_HIGH ? estimated : reportedSeconds;
    }
}
