package org.booklore.tsundoku.integration;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.booklore.model.dto.BookMetadata;
import org.booklore.tsundoku.catalog.HardcoverMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.Instant;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Remembers which catalogue book a delivered file is, so that importing it answers the request even when
 * the metadata chosen at import gives it another title (hl-67n.61).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class DeliveryService {

    /** A name this old may be another file by now. */
    static final Duration VALID = Duration.ofDays(90);

    private final DeliveryRepository deliveries;
    private final IntegrationRepository integrations;

    void delivered(String fileName, String catalogId, Long integrationId, Instant now) {
        deliveries.save(new DeliveryEntity(fileName, catalogId, now, integrationId));
    }

    /** Which tool put each recently delivered file into BookDrop, by file name (hl-67n.63). */
    @Transactional(readOnly = true)
    public Map<String, String> deliveredBy() {
        Map<Long, String> names = integrations.findAll().stream()
                .collect(Collectors.toMap(IntegrationEntity::getId, IntegrationEntity::getName));
        Map<String, String> out = new HashMap<>();
        for (DeliveryEntity d : deliveries.findByDeliveredAtAfter(Instant.now().minus(VALID))) {
            String name = d.getIntegrationId() == null ? null : names.get(d.getIntegrationId());
            if (name != null) {
                out.put(d.getFileName(), name);
            }
        }
        return out;
    }

    /** The catalogue id each recently delivered file was requested as, by file name (hl-67n.101). */
    @Transactional(readOnly = true)
    public Map<String, String> catalogIdsByFileName() {
        Map<String, String> out = new HashMap<>();
        for (DeliveryEntity d : deliveries.findByDeliveredAtAfter(Instant.now().minus(VALID))) {
            out.put(d.getFileName(), d.getCatalogId());
        }
        return out;
    }

    /** Fills the Hardcover book id of a file being imported. An id the metadata already has is kept: someone may have corrected it. */
    public void addKnownId(String fileName, BookMetadata metadata) {
        if (fileName == null || metadata == null
                || (metadata.getHardcoverBookId() != null && !metadata.getHardcoverBookId().isBlank())) {
            return;
        }
        deliveries.findById(fileName)
                .filter(d -> d.getDeliveredAt().plus(VALID).isAfter(Instant.now()))
                .ifPresent(d -> HardcoverMapper.parseId(d.getCatalogId()).ifPresent(id -> {
                    metadata.setHardcoverBookId(String.valueOf(id));
                    log.info("Import of '{}': Hardcover book {} from its delivery", fileName, id);
                }));
    }
}
