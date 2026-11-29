package org.booklore.tsundoku.catalog;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** One cached provider answer, stored as JSON of our own {@link Catalog} records. */
@Entity
@Table(name = "tsundoku_catalog_cache")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class CatalogCacheEntity {

    @Id
    @Column(name = "cache_key", length = 191)
    private String cacheKey;

    @Lob
    @Column(name = "payload", nullable = false, columnDefinition = "LONGTEXT")
    private String payload;

    @Column(name = "fetched_at", nullable = false)
    private Instant fetchedAt;
}
