package org.booklore.tsundoku.authors;

import org.booklore.model.entity.AuthorEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;

/**
 * The few author facts the info fetch needs, as id-only queries (hl-67n.24). The fetch used to
 * load every author, bios included, on each 15-minute sweep and on every status poll.
 */
public interface AuthorInfoQueries extends Repository<AuthorEntity, Long> {

    @Query("SELECT MAX(a.id) FROM AuthorEntity a")
    Long newestId();

    /** Unlocked and empty. TRIM matches spaces only; a bio of nothing but newlines counts as written. */
    @Query("SELECT a.id FROM AuthorEntity a WHERE a.descriptionLocked = false AND (a.description IS NULL OR TRIM(a.description) = '')")
    List<Long> idsMissingDescription();

    /** Photos are files, not columns, so the caller removes the ids that already have one. */
    @Query("SELECT a.id FROM AuthorEntity a WHERE a.photoLocked = false")
    List<Long> idsWithUnlockedPhoto();
}
