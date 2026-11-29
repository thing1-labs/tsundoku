package org.booklore.tsundoku.discovery;

import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface CatalogLinkRepository extends JpaRepository<CatalogLinkEntity, CatalogLinkEntity.Key> {

    List<CatalogLinkEntity> findByKindAndCatalogIdIn(CatalogLinkEntity.Kind kind, List<String> catalogIds);

    List<CatalogLinkEntity> findByKindAndLocalKeyIn(CatalogLinkEntity.Kind kind, Collection<String> localKeys);
}
