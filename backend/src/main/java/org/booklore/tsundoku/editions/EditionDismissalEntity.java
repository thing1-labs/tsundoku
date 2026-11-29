package org.booklore.tsundoku.editions;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** A pair of books the user marked as "not the same work". Low id first. */
@Entity
@Table(name = "tsundoku_edition_dismissal")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class EditionDismissalEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "book_low_id", nullable = false)
    private Long bookLowId;

    @Column(name = "book_high_id", nullable = false)
    private Long bookHighId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
