package org.booklore.tsundoku.integration;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** The latest report for one queued book and format. Per catalogue id: one download serves every requester. */
@Entity
@Table(name = "tsundoku_acquisition")
@IdClass(AcquisitionKey.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AcquisitionEntity {

    @Id
    @Column(name = "catalog_id", length = 64)
    private String catalogId;

    /** EBOOK or AUDIOBOOK; empty when the report named none. Never null: it is part of the key. */
    @Id
    @Column(name = "format", length = 16)
    private String format;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private AcquisitionState state;

    @Column(name = "progress")
    private Integer progress;

    @Column(name = "message", length = 500)
    private String message;

    @Column(name = "release_title", length = 500)
    private String releaseTitle;

    @Column(name = "integration_id")
    private Long integrationId;

    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
