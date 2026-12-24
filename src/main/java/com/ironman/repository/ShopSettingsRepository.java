package com.ironman.repository;

import com.ironman.model.ShopSettings;
import java.util.Optional;
import org.springframework.data.repository.Repository;

public interface ShopSettingsRepository extends Repository<ShopSettings, Integer> {
  /** The numbers of today. */
  Optional<ShopSettings> findTopByOrderByVersionDesc();
}
