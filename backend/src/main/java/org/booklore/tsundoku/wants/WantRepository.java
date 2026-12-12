package org.booklore.tsundoku.wants;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;
import java.util.Optional;

public interface WantRepository extends JpaRepository<WantEntity, Long> {

    List<WantEntity> findByUserIdOrderByCreatedAtDesc(Long userId);

    Optional<WantEntity> findByUserIdAndCatalogId(Long userId, String catalogId);

    List<WantEntity> findByCatalogId(String catalogId);

    List<WantEntity> findByCatalogIdIn(Collection<String> catalogIds);

    List<WantEntity> findAllByOrderByCreatedAtDesc();

    List<WantEntity> findByStatus(WantEntity.Status status);

    List<WantEntity> findByStatusIn(Collection<WantEntity.Status> statuses);

    List<WantEntity> findByCatalogIdAndStatus(String catalogId, WantEntity.Status status);
}
