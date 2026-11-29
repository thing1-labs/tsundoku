package org.booklore.tsundoku.editions;

import org.springframework.data.jpa.repository.JpaRepository;

public interface EditionDismissalRepository extends JpaRepository<EditionDismissalEntity, Long> {

    boolean existsByBookLowIdAndBookHighId(Long bookLowId, Long bookHighId);
}
