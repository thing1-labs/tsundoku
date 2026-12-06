package org.booklore.tsundoku.authors;

import lombok.extern.slf4j.Slf4j;
import org.booklore.exception.ApiError;
import org.booklore.model.entity.AuthorEntity;
import org.booklore.model.enums.MergeMetadataType;
import org.booklore.repository.AuthorRepository;
import org.booklore.service.metadata.MetadataManagementService;
import org.booklore.tsundoku.discovery.CatalogLinkEntity;
import org.booklore.tsundoku.discovery.CatalogLinkRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

/**
 * Lists library authors that look like duplicates and combines them (hl-67n.104).
 * <p>
 * Combining reuses upstream's consolidate, which moves the books and rewrites file metadata as
 * the library settings say. Before that, what upstream would lose is carried over to the author
 * kept: the Hardcover link (a fork table keyed by author id), the bio and the ASIN.
 */
@Slf4j
@Service
public class AuthorDuplicateService {

    /** One combine at a time from the UI; a bigger request is a mistake, not a use. */
    static final int MAX_MERGE = 50;

    private final AuthorDuplicateQueries queries;
    private final AuthorRepository authors;
    private final AuthorDismissalRepository dismissals;
    private final CatalogLinkRepository links;
    private final LinkedAuthors linkedAuthors;
    private final MetadataManagementService metadataManagement;

    public AuthorDuplicateService(AuthorDuplicateQueries queries, AuthorRepository authors, AuthorDismissalRepository dismissals,
                                  CatalogLinkRepository links, LinkedAuthors linkedAuthors, MetadataManagementService metadataManagement) {
        this.queries = queries;
        this.authors = authors;
        this.dismissals = dismissals;
        this.links = links;
        this.linkedAuthors = linkedAuthors;
        this.metadataManagement = metadataManagement;
    }

    public record MergeResult(long keptId, String keptName, int merged) {
    }

    @Transactional(readOnly = true)
    public List<AuthorDuplicateFinder.Group> suggestions() {
        List<Object[]> rows = queries.namesWithBookCounts();
        Map<Long, String> hardcover = linkedAuthors.hardcoverIds(rows.stream().map(r -> (Long) r[0]).toList());
        List<AuthorDuplicateFinder.Author> list = rows.stream()
                .filter(r -> r[1] != null)
                .map(r -> new AuthorDuplicateFinder.Author((Long) r[0], (String) r[1], ((Number) r[2]).longValue(), hardcover.get((Long) r[0])))
                .toList();
        Set<AuthorDuplicateFinder.Pair> different = new HashSet<>();
        for (AuthorDismissalEntity d : dismissals.findAll()) {
            different.add(new AuthorDuplicateFinder.Pair(d.getAuthorLowId(), d.getAuthorHighId()));
        }
        return AuthorDuplicateFinder.find(list, different);
    }

    /** Every pair among these authors is "not the same person". */
    @Transactional
    public void dismiss(List<Long> authorIds) {
        List<Long> ids = authorIds.stream().distinct().toList();
        if (ids.size() < 2 || ids.size() > MAX_MERGE) {
            throw ApiError.INVALID_INPUT.createException("Give between 2 and " + MAX_MERGE + " different authors.");
        }
        requireAll(ids);
        Instant now = Instant.now();
        for (int i = 0; i < ids.size(); i++) {
            for (int j = i + 1; j < ids.size(); j++) {
                AuthorDuplicateFinder.Pair p = AuthorDuplicateFinder.Pair.of(ids.get(i), ids.get(j));
                dismissals.save(new AuthorDismissalEntity(p.low(), p.high(), now));
            }
        }
    }

    @Transactional
    public MergeResult merge(long keepId, List<Long> mergeIds) {
        List<Long> merging = mergeIds.stream().distinct().toList();
        if (merging.isEmpty() || merging.size() > MAX_MERGE || merging.contains(keepId)) {
            throw ApiError.INVALID_INPUT.createException("Give the author to keep and 1 to " + MAX_MERGE + " other authors to combine into it.");
        }
        List<Long> all = new ArrayList<>(merging);
        all.add(keepId);
        Map<Long, AuthorEntity> byId = requireAll(all);
        AuthorEntity keep = byId.get(keepId);
        List<AuthorEntity> others = merging.stream().map(byId::get).toList();

        carryOverDetails(keep, others);
        carryOverLink(keepId, merging);

        metadataManagement.consolidateMetadata(MergeMetadataType.authors, List.of(keep.getName()),
                others.stream().map(AuthorEntity::getName).toList());
        log.info("Combined {} author(s) into author {}", others.size(), keepId);
        return new MergeResult(keepId, keep.getName(), others.size());
    }

    private void carryOverDetails(AuthorEntity keep, List<AuthorEntity> others) {
        boolean changed = false;
        if (!keep.isDescriptionLocked() && isBlank(keep.getDescription())) {
            Optional<String> bio = others.stream().map(AuthorEntity::getDescription).filter(d -> !isBlank(d)).findFirst();
            if (bio.isPresent()) {
                keep.setDescription(bio.get());
                changed = true;
            }
        }
        if (!keep.isAsinLocked() && isBlank(keep.getAsin())) {
            Optional<String> asin = others.stream().map(AuthorEntity::getAsin).filter(a -> !isBlank(a)).findFirst();
            if (asin.isPresent()) {
                keep.setAsin(asin.get());
                changed = true;
            }
        }
        if (changed) {
            authors.saveAndFlush(keep);
        }
    }

    /**
     * The kept author gets a Hardcover link from a combined one if it has none (one the user chose
     * by hand first). The combined authors' links go: their ids are about to stop existing.
     */
    private void carryOverLink(long keepId, List<Long> merging) {
        List<CatalogLinkEntity> theirs = links.findByKindAndLocalKeyIn(CatalogLinkEntity.Kind.AUTHOR,
                merging.stream().map(String::valueOf).toList());
        boolean keepLinked = links.findById(new CatalogLinkEntity.Key(CatalogLinkEntity.Kind.AUTHOR, String.valueOf(keepId)))
                .map(l -> l.getCatalogId() != null).orElse(false);
        if (!keepLinked) {
            theirs.stream().filter(l -> l.getCatalogId() != null)
                    .min(Comparator.comparing((CatalogLinkEntity l) -> !l.isChosenByUser()))
                    .ifPresent(l -> links.save(CatalogLinkEntity.builder().kind(CatalogLinkEntity.Kind.AUTHOR)
                            .localKey(String.valueOf(keepId)).catalogId(l.getCatalogId()).catalogName(l.getCatalogName())
                            .chosenByUser(l.isChosenByUser()).linkedAt(Instant.now()).build()));
        }
        links.deleteAll(theirs);
    }

    private Map<Long, AuthorEntity> requireAll(List<Long> ids) {
        Map<Long, AuthorEntity> byId = new HashMap<>();
        for (AuthorEntity a : authors.findAllById(ids)) {
            byId.put(a.getId(), a);
        }
        for (Long id : ids) {
            if (!byId.containsKey(id)) {
                throw ApiError.AUTHOR_NOT_FOUND.createException(id);
            }
        }
        return byId;
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
