package org.booklore.tsundoku.authors;

import jakarta.persistence.*;
import lombok.*;

import java.io.Serializable;
import java.time.Instant;

/** Two library authors the user said are different people (hl-67n.104). Low id first. */
@Entity
@Table(name = "tsundoku_author_dismissal")
@IdClass(AuthorDismissalEntity.Key.class)
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
public class AuthorDismissalEntity {

    @Id
    @Column(name = "author_low_id")
    private Long authorLowId;

    @Id
    @Column(name = "author_high_id")
    private Long authorHighId;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Data
    @NoArgsConstructor
    @AllArgsConstructor
    public static class Key implements Serializable {
        private Long authorLowId;
        private Long authorHighId;
    }
}
