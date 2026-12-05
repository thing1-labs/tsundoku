package org.booklore.tsundoku.integration;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** One report in a queued book's history. */
@Entity
@Table(name = "tsundoku_acquisition_event")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AcquisitionEventEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "catalog_id", nullable = false, length = 64)
    private String catalogId;

    @Column(name = "format", nullable = false, length = 16)
    private String format;

    @Column(name = "integration_id")
    private Long integrationId;

    @Enumerated(EnumType.STRING)
    @Column(name = "state", nullable = false, length = 16)
    private AcquisitionState state;

    @Column(name = "progress")
    private Integer progress;

    @Column(name = "message", length = 500)
    private String message;

    @Column(name = "release_title", length = 500)
    private String releaseTitle;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;
}
