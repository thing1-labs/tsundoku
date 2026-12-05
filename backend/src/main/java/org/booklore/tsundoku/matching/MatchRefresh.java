package org.booklore.tsundoku.matching;

import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.Book;
import org.booklore.model.dto.BookMetadata;
import org.booklore.model.dto.request.MetadataRefreshOptions;
import org.booklore.model.enums.MetadataProvider;
import org.booklore.model.enums.MetadataReplaceMode;

import java.util.Objects;

/**
 * Tsundoku rules for a metadata fetch: a match updates everything it has a value for (title,
 * cover, ...), so a provider's result is only used when it is plausibly the same book.
 */
@Slf4j
public final class MatchRefresh {

    private MatchRefresh() {
    }

    /**
     * Told what each plausibility check decided, for the Review Matches page (hl-67n.22). A static
     * hook because the checks are called from upstream code that has no Spring bean at hand;
     * {@link MatchRejections} registers itself here.
     */
    public interface Outcome {
        void accepted(Book book, BookMetadata fetched);

        void rejected(Book book, BookMetadata fetched, String reason);
    }

    private static volatile Outcome outcome;

    static void reportTo(Outcome o) {
        outcome = o;
    }

    static void stopReportingTo(Outcome o) {
        if (outcome == o) {
            outcome = null;
        }
    }

    /** The same options with another replace mode (and no review step, covers included); unchanged when {@code mode} is null. */
    public static MetadataRefreshOptions withReplaceMode(MetadataRefreshOptions options, MetadataReplaceMode mode) {
        if (mode == null || options == null) {
            return options;
        }
        return MetadataRefreshOptions.builder()
                .libraryId(options.getLibraryId())
                .refreshCovers(true)
                .mergeCategories(options.isMergeCategories())
                .reviewBeforeApply(false)
                .replaceMode(mode)
                .fieldOptions(options.getFieldOptions())
                .enabledFields(options.getEnabledFields())
                .build();
    }

    /**
     * Is this provider result plausibly the book we hold? Unless it is the very book the user tied
     * this one to (a locked provider id from Fix Match): its title has to agree with ours, it must
     * not be a book about ours (a summary or study guide), and when both sides name authors they
     * must share one (hl-67n.33). When the fetch knows what the book's own file says
     * ({@link FileIdentity}), the match has to fit that too (hl-67n.45).
     */
    public static boolean isPlausible(Book book, BookMetadata fetched) {
        BookMetadata ours = book == null ? null : book.getMetadata();
        String ourTitle = ours != null && ours.getTitle() != null ? ours.getTitle() : (book == null ? null : book.getTitle());
        if (fetched == null) {
            return true;
        }
        if (isPinned(ours, fetched)) {
            report(book, fetched, null);
            return true;
        }
        String reason = null;
        if (!MatchCheck.titlesAgree(ourTitle, fetched.getTitle(), fetched.getSubtitle())) {
            reason = "not the same title";
        } else if (MatchCheck.isCompanionTo(ourTitle, fetched.getTitle(), fetched.getSubtitle())) {
            reason = "a book about it (summary, guide...)";
        } else if (!MatchCheck.authorsAgree(ours == null ? null : ours.getAuthors(), fetched.getAuthors())) {
            reason = "no author in common";
        } else if (book != null && book.getFileIdentity() != null) {
            reason = book.getFileIdentity().conflictWith(fetched); // the record may already hold a wrong match (hl-67n.45)
        }
        report(book, fetched, reason);
        if (reason == null) {
            return true;
        }
        log.warn("Metadata fetch: ignoring {} result '{}' for book {} '{}': {}",
                fetched.getProvider(), fetched.getTitle(), book == null ? null : book.getId(), ourTitle, reason);
        return false;
    }

    private static void report(Book book, BookMetadata fetched, String reason) {
        Outcome o = outcome;
        if (o == null || book == null || book.getId() == null) {
            return;
        }
        try {
            if (reason == null) {
                o.accepted(book, fetched);
            } else {
                o.rejected(book, fetched, reason);
            }
        } catch (RuntimeException e) {
            // Bookkeeping for a review page must never break a fetch.
            log.warn("Match review: could not record the outcome for book {}: {}", book.getId(), e.getClass().getSimpleName());
        }
    }

    /**
     * One provider's result, or null when that provider fails. Upstream lets the exception end the
     * whole book's fetch: Amazon answering 404 for a withdrawn Kindle ASIN (Deathly Hallows,
     * B00728DY9W, dev 11-28) meant Hardcover and the others were never asked.
     */
    public static BookMetadata orSkip(MetadataProvider provider, Book book, java.util.function.Supplier<BookMetadata> fetch) {
        try {
            return fetch.get();
        } catch (RuntimeException e) {
            log.warn("Metadata fetch: {} failed for book {} '{}', trying the other sources: {}", provider,
                    book == null ? null : book.getId(), book == null ? null : book.getTitle(), rootMessage(e));
            return null;
        }
    }

    static String rootMessage(Throwable e) {
        Throwable t = e;
        while (t.getCause() != null && t.getCause() != t) {
            t = t.getCause();
        }
        String message = t.getMessage() == null ? "" : t.getMessage().replaceAll("\\?[^\\s\\]]*", "?…"); // a query string can carry an API key
        return t.getClass().getSimpleName() + ": " + message;
    }

    private static boolean isPinned(BookMetadata ours, BookMetadata fetched) {
        if (ours == null) {
            return false;
        }
        if (fetched.getProvider() == MetadataProvider.Hardcover) {
            return Boolean.TRUE.equals(ours.getHardcoverBookIdLocked()) && same(ours.getHardcoverBookId(), fetched.getHardcoverBookId());
        }
        if (fetched.getProvider() == MetadataProvider.GoodReads) {
            return Boolean.TRUE.equals(ours.getGoodreadsIdLocked()) && same(ours.getGoodreadsId(), fetched.getGoodreadsId());
        }
        return false;
    }

    private static boolean same(String a, String b) {
        return a != null && b != null && Objects.equals(a.trim(), b.trim());
    }
}
