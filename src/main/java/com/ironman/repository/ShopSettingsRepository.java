package com.ironman.repository;

import com.ironman.model.ShopSettings;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.repository.Repository;

public interface ShopSettingsRepository extends Repository<ShopSettings, Integer> {
  /** The numbers of today. */
  Optional<ShopSettings> findTopByOrderByVersionDesc();

  @EntityGraph(attributePaths = "changedBy")
  List<ShopSettings> findTop40ByOrderByVersionDesc();

  /** Only a new version. The database refuses to change an old one. */
  ShopSettings saveAndFlush(ShopSettings next);
}
