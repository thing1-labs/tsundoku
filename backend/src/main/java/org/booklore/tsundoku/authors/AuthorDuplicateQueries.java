package org.booklore.tsundoku.authors;

import org.booklore.model.entity.AuthorEntity;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;

import java.util.List;

/** Every author's id, name and book count, without loading bios (hl-67n.104). */
public interface AuthorDuplicateQueries extends Repository<AuthorEntity, Long> {

    /** Rows of {id, name, book count}; authors with no books are included, they are duplicates too. */
    @Query("SELECT a.id, a.name, COUNT(bm) FROM AuthorEntity a LEFT JOIN a.bookMetadataEntityList bm GROUP BY a.id, a.name")
    List<Object[]> namesWithBookCounts();
}
