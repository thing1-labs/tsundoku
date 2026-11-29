package org.booklore.tsundoku.authors;

import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.AuthorSearchResult;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.repository.AuthorRepository;
import org.booklore.service.browse.AuthorPhotoIndex;
import org.booklore.service.metadata.parser.AudnexusAuthorParser;
import org.booklore.tsundoku.catalog.Catalog;
import org.booklore.tsundoku.catalog.CatalogService;
import org.booklore.tsundoku.catalog.CatalogUnavailableException;
import org.booklore.tsundoku.catalog.CatalogUnavailableException.Reason;
import org.booklore.tsundoku.discovery.CatalogLinkService;
import org.booklore.tsundoku.discovery.LinkPicker;
import org.booklore.tsundoku.state.TsundokuState;
import org.booklore.util.FileService;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Paths;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Fills in missing author bios and photos in bulk: Hardcover first, then Audible (Audnexus) for
 * authors Hardcover doesn't know.
 *
 * <p>If Hardcover stops answering mid-run (daily quota used up, key rejected), the run stops too
 * and the remaining authors wait for the next run: filling them from Audible would take the
 * weaker source for authors Hardcover may well know (hl-67n.24). Without a Hardcover key at all,
 * Audible is the only source and the run carries on with it.
 *
 * <p>Only empty fields are filled, and locked fields are never touched, so nothing someone wrote
 * or chose by hand is overwritten. One run at a time, on its own thread; the authors page polls
 * {@link #status()}.
 *
 * <p>New authors (from a library scan, an upload, Bookdrop) are fetched automatically: every
 * 15 minutes, authors with an id above the last one seen are processed. The first sweep only
 * records where it starts, so existing authors are left for the button. The mark moves forward
 * chunk by chunk as authors are done, so a restart or a stop mid-run leaves the rest for the
 * next sweep.
 */
@Slf4j
@Service
public class AuthorInfoFetcher {

    static final String WATERMARK = "authors.info-fetch.last-seen-id";
    private static final int CHUNK = 25;
    private static final String REGION = "us";

    public enum Trigger {MANUAL, AUTOMATIC}

    public record Progress(boolean running, Trigger trigger, int total, int done, int updated, int notFound,
                           int failed, Reason hardcoverStopped, Instant startedAt, Instant finishedAt) {
        static final Progress IDLE = new Progress(false, null, 0, 0, 0, 0, 0, null, null, null);
    }

    public record Status(Progress progress, int missing) {
    }

    enum Outcome {UPDATED, NOTHING_NEW, NOT_FOUND, FAILED}

    private final AuthorRepository authors;
    private final AuthorInfoQueries queries;
    private final AuthorPhotoIndex photos;
    private final CatalogLinkService links;
    private final CatalogService catalog;
    private final AudnexusAuthorParser audnexus;
    private final FileService fileService;
    private final TsundokuState state;
    private final TransactionTemplate tx;
    private final ExecutorService worker = Executors.newSingleThreadExecutor(
            Thread.ofPlatform().daemon().name("tsundoku-author-info").factory());

    private volatile Progress progress = Progress.IDLE;

    public AuthorInfoFetcher(AuthorRepository authors, AuthorInfoQueries queries, AuthorPhotoIndex photos, CatalogLinkService links,
                             CatalogService catalog, AudnexusAuthorParser audnexus, FileService fileService,
                             TsundokuState state, TransactionTemplate tx) {
        this.authors = authors;
        this.queries = queries;
        this.photos = photos;
        this.links = links;
        this.catalog = catalog;
        this.audnexus = audnexus;
        this.fileService = fileService;
        this.state = state;
        this.tx = tx;
    }

    public Status status() {
        return new Status(progress, progress.running() ? progress.total() - progress.done() : missing().size());
    }

    /** Starts a run over every author with a missing bio or photo (unless one is already running). */
    public synchronized Status startManual() {
        if (!progress.running()) {
            start(Trigger.MANUAL, missing(), null);
        }
        return status();
    }

    @Scheduled(initialDelay = 5 * 60_000, fixedDelay = 15 * 60_000)
    public void sweepNewAuthors() {
        Long max = queries.newestId();
        long newest = max == null ? 0 : max;
        Optional<Long> seen = state.getLong(WATERMARK);
        if (seen.isEmpty()) {
            state.set(WATERMARK, String.valueOf(newest));
            log.info("Author info: automatic fetch starts with authors after id {}", newest);
            return;
        }
        if (newest <= seen.get()) {
            return;
        }
        synchronized (this) {
            if (progress.running()) {
                return; // the next sweep picks them up
            }
            List<Long> fresh = missing().stream().filter(id -> id > seen.get()).toList();
            if (fresh.isEmpty()) {
                state.set(WATERMARK, String.valueOf(newest));
            } else {
                log.info("Author info: fetching {} new author(s)", fresh.size());
                start(Trigger.AUTOMATIC, fresh, newest); // the run moves the mark as it goes
            }
        }
    }

    @PreDestroy
    void stop() {
        worker.shutdownNow();
    }

    /** Ids, ascending, of authors with an empty, unlocked bio or no photo (and photo not locked). */
    List<Long> missing() {
        Set<Long> withPhoto = photos.authorIdsWithPhoto();
        TreeSet<Long> ids = new TreeSet<>(queries.idsMissingDescription());
        for (Long id : queries.idsWithUnlockedPhoto()) {
            if (!withPhoto.contains(id)) {
                ids.add(id);
            }
        }
        return List.copyOf(ids);
    }

    /** {@code watermark}: for an automatic run, where the mark ends once every author is done. */
    private void start(Trigger trigger, List<Long> ids, Long watermark) {
        progress = new Progress(true, trigger, ids.size(), 0, 0, 0, 0, null, Instant.now(), null);
        worker.submit(() -> run(ids, watermark));
    }

    private void run(List<Long> ids, Long watermark) {
        Reason stopped = null;
        boolean complete = false;
        try {
            for (int i = 0; i < ids.size(); i += CHUNK) {
                List<Long> chunk = ids.subList(i, Math.min(ids.size(), i + CHUNK));
                stopped = chunk(chunk, stopped);
                if (endsRun(stopped) || Thread.currentThread().isInterrupted()) {
                    break;
                }
                if (watermark != null) {
                    state.set(WATERMARK, String.valueOf(chunk.getLast()));
                }
            }
            complete = !endsRun(stopped) && !Thread.currentThread().isInterrupted();
            if (complete && watermark != null) {
                state.set(WATERMARK, String.valueOf(watermark));
            }
        } catch (RuntimeException e) {
            log.error("Author info fetch stopped", e);
        } finally {
            Progress p = progress;
            progress = new Progress(false, p.trigger(), p.total(), p.done(), p.updated(), p.notFound(), p.failed(),
                    stopped, p.startedAt(), Instant.now());
            log.info("Author info fetch {}: {} of {} done, {} updated, {} not found, {} failed{}", complete ? "finished" : "stopped",
                    p.done(), p.total(), p.updated(), p.notFound(), p.failed(), stopped == null ? "" : ", Hardcover stopped: " + stopped);
        }
    }

    /**
     * One chunk: link to Hardcover one by one, fetch the profiles in one request, then fill in.
     * When Hardcover stops for good (quota, key), authors it never got to answer for are left
     * alone, not handed to Audible.
     */
    private Reason chunk(List<Long> ids, Reason stopped) {
        Map<Long, String> hardcoverIds = new HashMap<>();
        Set<Long> unanswered = new HashSet<>();
        for (Long id : ids) {
            if (stopped != null) {
                unanswered.add(id);
                continue;
            }
            try {
                CatalogLinkService.Resolution link = links.author(id);
                if (link.found()) {
                    hardcoverIds.put(id, link.catalogId());
                }
            } catch (CatalogUnavailableException e) {
                stopped = stopsHardcover(e.reason()) ? e.reason() : null;
                if (stopped != null) {
                    unanswered.add(id);
                }
            } catch (RuntimeException e) {
                log.warn("Author info: Hardcover link for author {} failed: {}", id, e.getMessage());
            }
        }
        Map<String, Catalog.Author> profiles = Map.of();
        if (!hardcoverIds.isEmpty()) {
            try {
                profiles = catalog.authorProfiles(hardcoverIds.values());
            } catch (CatalogUnavailableException e) {
                if (stopsHardcover(e.reason())) {
                    stopped = e.reason();
                    unanswered.addAll(hardcoverIds.keySet());
                }
            }
        }
        if (stopped == Reason.NOT_CONFIGURED) {
            unanswered.clear(); // no Hardcover at all: Audible is the only source, not the weaker one
        }
        for (Long id : ids) {
            if (unanswered.contains(id)) {
                continue;
            }
            Outcome outcome;
            try {
                String hardcoverId = hardcoverIds.get(id);
                outcome = fetchOne(id, hardcoverId == null ? null : profiles.get(hardcoverId));
            } catch (RuntimeException e) {
                log.warn("Author info: author {} failed: {}", id, e.getMessage());
                outcome = Outcome.FAILED;
            }
            count(outcome, stopped);
        }
        return stopped;
    }

    private Outcome fetchOne(long id, Catalog.Author hardcover) {
        AuthorEntity author = authors.findById(id).orElse(null);
        if (author == null) {
            return Outcome.FAILED;
        }
        if (hardcover != null && HardcoverAuthorParser.hasInfo(hardcover)) {
            return fill(id, hardcover.bio(), hardcover.imageUrl(), null);
        }
        // Not on Hardcover: Audible. Its quick search returns the first hit, so check it's the same name.
        AuthorSearchResult audible = audnexus.quickSearch(author.getName(), REGION);
        if (audible == null || audible.getName() == null || !LinkPicker.personKey(audible.getName()).equals(LinkPicker.personKey(author.getName()))) {
            return Outcome.NOT_FOUND;
        }
        return fill(id, audible.getDescription(), audible.getImageUrl(), audible.getAsin());
    }

    /** Fills only what's empty and not locked. */
    private Outcome fill(long id, String description, String imageUrl, String asin) {
        Boolean changed = tx.execute(s -> {
            AuthorEntity a = authors.findById(id).orElseThrow();
            boolean c = false;
            if (needsDescription(a) && description != null && !description.isBlank()) {
                a.setDescription(description.trim());
                c = true;
            }
            if (!a.isAsinLocked() && (a.getAsin() == null || a.getAsin().isBlank()) && asin != null && !asin.isBlank()) {
                a.setAsin(asin);
                c = true;
            }
            if (c) {
                authors.save(a);
            }
            return c;
        });
        boolean photo = false;
        AuthorEntity a = authors.findById(id).orElseThrow();
        if (!a.isPhotoLocked() && !photos.authorIdsWithPhoto().contains(id) && !hasPhotoFile(id)
                && imageUrl != null && !imageUrl.isBlank()) {
            fileService.createAuthorThumbnailFromUrl(id, imageUrl);
            photo = hasPhotoFile(id);
        }
        return Boolean.TRUE.equals(changed) || photo ? Outcome.UPDATED : Outcome.NOTHING_NEW;
    }

    private synchronized void count(Outcome outcome, Reason stopped) {
        Progress p = progress;
        progress = new Progress(true, p.trigger(), p.total(), p.done() + 1,
                p.updated() + (outcome == Outcome.UPDATED ? 1 : 0),
                p.notFound() + (outcome == Outcome.NOT_FOUND || outcome == Outcome.NOTHING_NEW ? 1 : 0),
                p.failed() + (outcome == Outcome.FAILED ? 1 : 0), stopped, p.startedAt(), null);
    }

    /** Quota or key problems last the rest of the run; a slow-down or a blip doesn't. */
    private static boolean stopsHardcover(Reason reason) {
        return reason == Reason.QUOTA_EXHAUSTED || reason == Reason.KEY_REJECTED || reason == Reason.NOT_CONFIGURED;
    }

    /** Hardcover stopped while it is set up: leave the rest for a later run (see class comment). */
    private static boolean endsRun(Reason stopped) {
        return stopped != null && stopped != Reason.NOT_CONFIGURED;
    }

    private static boolean needsDescription(AuthorEntity a) {
        return !a.isDescriptionLocked() && (a.getDescription() == null || a.getDescription().isBlank());
    }

    private boolean hasPhotoFile(long id) {
        return Files.exists(Paths.get(fileService.getAuthorThumbnailFile(id)));
    }
}
