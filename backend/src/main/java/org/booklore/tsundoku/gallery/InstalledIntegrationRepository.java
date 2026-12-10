package org.booklore.tsundoku.gallery;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface InstalledIntegrationRepository extends JpaRepository<InstalledIntegrationEntity, Long> {

    Optional<InstalledIntegrationEntity> findByManifestId(String manifestId);

    Optional<InstalledIntegrationEntity> findByIntegrationId(Long integrationId);
}
