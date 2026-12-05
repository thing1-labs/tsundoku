package org.booklore.tsundoku.integration;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AcquisitionEventRepository extends JpaRepository<AcquisitionEventEntity, Long> {

    List<AcquisitionEventEntity> findByCatalogIdOrderByCreatedAtAscIdAsc(String catalogId);
}
