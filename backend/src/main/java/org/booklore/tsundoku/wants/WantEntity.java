package org.booklore.tsundoku.wants;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

/** A book one user wants. See V3__Discovery_and_wants.sql for the status rules. */
@Entity
@Table(name = "tsundoku_want")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class WantEntity {

    public enum Status {
        /**
         * On the user's list only, not a request: books imported from Hardcover land here, so an
         * import of up to 500 books does not fill the admins' queue (Jarod, hl-67n.24, 11-18).
         * Want turns it into a request.
         */
        LISTED,
        /** On the user's list. For a non-admin this is also a request an admin can Get or decline. */
        WANTED,
        /** An admin pressed Get; waits for acquisition (F4). */
        QUEUED,
        /** An admin said no to this request. */
        DECLINED,
        /**
         * The book is in the requester's libraries in the formats they asked for, or the acquisition tool reported it
         * imported (a collection that contains it counts: Jarod, 12-10). Off the list, in the history (hl-67n.13.2).
         */
        ARRIVED
    }

    /** Which edition kinds the user is after. */
    /** ANY is either kind, whichever is found; BOTH is the ebook and the audiobook (hl-67n.64). */
    public enum Formats {ANY, EBOOK, AUDIOBOOK, BOTH}

    public enum Origin {MANUAL, HARDCOVER}

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "user_id", nullable = false)
    private Long userId;

    @Column(name = "catalog_id", nullable = false, length = 64)
    private String catalogId;

    @Column(name = "title", nullable = false, length = 500)
    private String title;

    /** Author names separated by "; ". */
    @Column(name = "authors", length = 500)
    private String authors;

    @Column(name = "series_name")
    private String seriesName;

    @Column(name = "series_position")
    private Float seriesPosition;

    @Column(name = "image_url", length = 1000)
    private String imageUrl;

    @Column(name = "release_year")
    private Integer releaseYear;

    @Enumerated(EnumType.STRING)
    @Column(name = "formats", nullable = false, length = 16)
    @Builder.Default
    private Formats formats = Formats.ANY;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 16)
    @Builder.Default
    private Status status = Status.WANTED;

    @Enumerated(EnumType.STRING)
    @Column(name = "origin", nullable = false, length = 16)
    @Builder.Default
    private Origin origin = Origin.MANUAL;

    @Column(name = "note", length = 500)
    private String note;

    @Column(name = "created_at", nullable = false)
    private Instant createdAt;

    @Column(name = "decided_by")
    private Long decidedBy;

    @Column(name = "decided_at")
    private Instant decidedAt;

    @Column(name = "arrived_at")
    private Instant arrivedAt;

    @PrePersist
    void onCreate() {
        if (createdAt == null) {
            createdAt = Instant.now();
        }
    }
}
