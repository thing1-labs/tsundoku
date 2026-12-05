package org.booklore.tsundoku.integration;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** A file a tool put into BookDrop, and the catalogue book it is. See V8__Deliveries.sql. */
@Entity
@Table(name = "tsundoku_delivery")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class DeliveryEntity {

    @Id
    @Column(name = "file_name", length = 512)
    private String fileName;

    @Column(name = "catalog_id", nullable = false, length = 64)
    private String catalogId;

    @Column(name = "delivered_at", nullable = false)
    private Instant deliveredAt;

    @Column(name = "integration_id")
    private Long integrationId;
}
