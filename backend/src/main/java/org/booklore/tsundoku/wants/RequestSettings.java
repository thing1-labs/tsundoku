package org.booklore.tsundoku.wants;

import jakarta.validation.constraints.NotNull;
import org.booklore.tsundoku.state.TsundokuState;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;

/**
 * Tsundoku (hl-67n.44): the admins' choices for user requests, kept in {@code tsundoku_state}. They apply to
 * requests whatever tool (if any) fetches the books, so they live with the wishlist, not the integrations.
 * Defaults are Jarod's (11-30): approve late joiners; copy ebooks, hardlink audiobooks.
 * The state keys kept their first names ("acquisition.*") so values saved on dev survive the move.
 */
@Component
public class RequestSettings {

    /** How a book that is in a library the requester can't see reaches theirs. */
    public enum LocalCopy { COPY, HARDLINK }

    public record Values(boolean approveLateJoiners, @NotNull LocalCopy ebookCopy, @NotNull LocalCopy audiobookCopy) {
    }

    public static final Values DEFAULTS = new Values(true, LocalCopy.COPY, LocalCopy.HARDLINK);

    static final String LATE_JOINERS = "acquisition.approve_late_joiners";
    static final String EBOOK_COPY = "acquisition.local_copy.ebook";
    static final String AUDIOBOOK_COPY = "acquisition.local_copy.audiobook";

    private final TsundokuState state;

    public RequestSettings(TsundokuState state) {
        this.state = state;
    }

    public Values get() {
        return new Values(
                state.get(LATE_JOINERS).map(Boolean::parseBoolean).orElse(DEFAULTS.approveLateJoiners()),
                copy(EBOOK_COPY, DEFAULTS.ebookCopy()),
                copy(AUDIOBOOK_COPY, DEFAULTS.audiobookCopy()));
    }

    public boolean approveLateJoiners() {
        return get().approveLateJoiners();
    }

    @Transactional
    public Values set(Values v) {
        state.set(LATE_JOINERS, Boolean.toString(v.approveLateJoiners()));
        state.set(EBOOK_COPY, v.ebookCopy().name());
        state.set(AUDIOBOOK_COPY, v.audiobookCopy().name());
        return get();
    }

    private LocalCopy copy(String name, LocalCopy fallback) {
        return state.get(name).map(s -> {
            try {
                return LocalCopy.valueOf(s.toUpperCase(Locale.ROOT));
            } catch (IllegalArgumentException e) {
                return fallback;   // a hand-edited row should not break the requests page
            }
        }).orElse(fallback);
    }
}
