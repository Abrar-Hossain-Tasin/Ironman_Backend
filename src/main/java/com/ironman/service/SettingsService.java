package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.pricing.AreaResponse;
import com.ironman.model.Area;
import com.ironman.model.ShopSettings;
import com.ironman.repository.AreaRepository;
import com.ironman.repository.ShopSettingsRepository;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What the shop decides about itself. */
@Service
@RequiredArgsConstructor
public class SettingsService {
  private final AreaRepository areaRepository;
  private final ShopSettingsRepository shopSettingsRepository;

  @Transactional(readOnly = true)
  public List<AreaResponse> areas() {
    return areaRepository.findByActiveTrueOrderByDisplayOrderAscNameAsc().stream().map(AreaResponse::from).toList();
  }

  /** Only an area that the shop serves today. */
  public Area servedArea(UUID id) {
    return areaRepository.findById(id).filter(Area::isActive)
        .orElseThrow(() -> new BadRequestException("We do not come to this area yet. Please call us."));
  }

  /** Delivery charge, limits and the like, as they are today. */
  @Transactional(readOnly = true)
  public ShopSettings numbers() {
    return shopSettingsRepository.findTopByOrderByVersionDesc()
        .orElseThrow(() -> new IllegalStateException("shop_settings is empty"));
  }
}
