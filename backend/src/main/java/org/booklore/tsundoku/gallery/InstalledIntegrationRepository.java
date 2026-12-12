package org.booklore.tsundoku.gallery;

import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.Set;

public interface InstalledIntegrationRepository extends JpaRepository<InstalledIntegrationEntity, Long> {

    Optional<InstalledIntegrationEntity> findByManifestId(String manifestId);

    Optional<InstalledIntegrationEntity> findByIntegrationId(Long integrationId);

    /** Tokens that belong to a gallery row: managed there, not under Manual tokens (hl-67n.117). */
    @Query("SELECT e.integrationId FROM InstalledIntegrationEntity e WHERE e.integrationId IS NOT NULL")
    Set<Long> linkedIntegrationIds();
}
