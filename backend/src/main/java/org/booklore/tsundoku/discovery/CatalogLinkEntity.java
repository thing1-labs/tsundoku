package org.booklore.tsundoku.discovery;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;

/** Which catalogue author or series a library author or series is (null catalogId = none found). */
@Entity
@Table(name = "tsundoku_catalog_link")
@IdClass(CatalogLinkEntity.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class CatalogLinkEntity {

    public enum Kind {AUTHOR, SERIES}

    @Id
    @Enumerated(EnumType.STRING)
    @Column(name = "kind", length = 16)
    private Kind kind;

    @Id
    @Column(name = "local_key", length = 191)
    private String localKey;

    @Column(name = "catalog_id", length = 64)
    private String catalogId;

    @Column(name = "catalog_name")
    private String catalogName;

    @Column(name = "chosen_by_user", nullable = false)
    private boolean chosenByUser;

    @Column(name = "linked_at", nullable = false)
    private Instant linkedAt;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Key implements Serializable {
        private Kind kind;
        private String localKey;
    }
}
