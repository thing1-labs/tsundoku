package org.booklore.tsundoku.authors;

import org.springframework.data.jpa.repository.JpaRepository;

public interface AuthorDismissalRepository extends JpaRepository<AuthorDismissalEntity, AuthorDismissalEntity.Key> {
}
