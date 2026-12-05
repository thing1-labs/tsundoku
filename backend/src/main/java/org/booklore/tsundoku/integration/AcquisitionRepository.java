package org.booklore.tsundoku.integration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface AcquisitionRepository extends JpaRepository<AcquisitionEntity, AcquisitionKey> {

    List<AcquisitionEntity> findByCatalogId(String catalogId);

    List<AcquisitionEntity> findByCatalogIdIn(Collection<String> catalogIds);
}
