package org.booklore.tsundoku.integration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface IntegrationRepository extends JpaRepository<IntegrationEntity, Long> {

    Optional<IntegrationEntity> findByTokenHash(String tokenHash);

    List<IntegrationEntity> findAllByOrderByCreatedAtDesc();
}
