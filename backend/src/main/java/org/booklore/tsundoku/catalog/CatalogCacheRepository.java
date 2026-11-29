package org.booklore.tsundoku.catalog;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.Instant;

public interface CatalogCacheRepository extends JpaRepository<CatalogCacheEntity, String> {

    /** One statement, so the LONGTEXT payloads are never loaded just to be deleted. */
    @Modifying
    @Query("DELETE FROM CatalogCacheEntity c WHERE c.fetchedAt < :cutoff")
    int deleteFetchedBefore(@Param("cutoff") Instant cutoff);
}
