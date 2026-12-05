package org.booklore.tsundoku.integration;

import org.springframework.data.jpa.repository.JpaRepository;

public interface DeliveryRepository extends JpaRepository<DeliveryEntity, String> {

    java.util.List<DeliveryEntity> findByDeliveredAtAfter(java.time.Instant since);
}
