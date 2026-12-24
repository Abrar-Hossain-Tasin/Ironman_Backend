package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.pricing.ClothingTypeResponse;
import com.ironman.dto.pricing.PriceHistoryResponse;
import com.ironman.dto.pricing.PricingResponse;
import com.ironman.dto.pricing.PricingUpdateRequest;
import com.ironman.dto.pricing.ServiceCategoryResponse;
import com.ironman.model.ServicePricing;
import com.ironman.repository.ClothingTypeRepository;
import com.ironman.repository.ServiceCategoryRepository;
import com.ironman.repository.ServicePricingRepository;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class PricingService {
  private final ServiceCategoryRepository serviceCategoryRepository;
  private final ClothingTypeRepository clothingTypeRepository;
  private final ServicePricingRepository servicePricingRepository;
  private final PrincipalService principalService;
  private final HistoryService historyService;

  @Transactional(readOnly = true)
  public List<ServiceCategoryResponse> activeCategories() {
    return serviceCategoryRepository.findByActiveTrueOrderByDisplayOrderAscNameAsc().stream()
        .map(ServiceCategoryResponse::from)
        .toList();
  }

  @Transactional(readOnly = true)
  public List<ClothingTypeResponse> activeClothingTypes() {
    return clothingTypeRepository.findByActiveTrueOrderByDisplayOrderAscNameAsc().stream()
        .map(ClothingTypeResponse::from)
        .toList();
  }

  @Transactional(readOnly = true)
  public List<PricingResponse> currentPricing() {
    return servicePricingRepository.findToday().stream().map(PricingResponse::from).toList();
  }

  @Transactional(readOnly = true)
  public PricingResponse currentPrice(UUID categoryId, UUID clothingTypeId) {
    return servicePricingRepository.findToday(categoryId, clothingTypeId)
        .map(PricingResponse::from)
        .orElseThrow(() -> new NotFoundException("Current price not found"));
  }

  /** Every price there ever was, the newest first. */
  @Transactional(readOnly = true)
  public List<PriceHistoryResponse> history() {
    return servicePricingRepository.findHistory().stream().map(PriceHistoryResponse::from).toList();
  }

  /** The old price ends at the same moment. If two people do this at once, the database refuses the second one. */
  @Transactional
  public PricingResponse setPrice(PricingUpdateRequest request) {
    var category = serviceCategoryRepository.findById(request.serviceCategoryId())
        .orElseThrow(() -> new NotFoundException("Service category not found"));
    var clothingType = clothingTypeRepository.findById(request.clothingTypeId())
        .orElseThrow(() -> new NotFoundException("Clothing type not found"));
    Instant now = Instant.now();
    servicePricingRepository.findToday(category.getId(), clothingType.getId()).ifPresent(old -> {
      if (old.getPrice().compareTo(request.price()) == 0) {
        throw new BadRequestException("This is already the price.");
      }
      old.setEffectiveTo(now);
      servicePricingRepository.saveAndFlush(old);
    });
    var pricing = new ServicePricing();
    pricing.setServiceCategory(category);
    pricing.setClothingType(clothingType);
    pricing.setPrice(request.price());
    pricing.setEffectiveFrom(now);
    pricing.setSetByAdmin(principalService.currentUser());
    pricing.setReason(request.reason().trim());
    return PricingResponse.from(servicePricingRepository.save(pricing));
  }

  /** From now on this service is not offered for this cloth type. */
  @Transactional
  public void endPrice(UUID id, String reason) {
    ServicePricing pricing = servicePricingRepository.findById(id)
        .orElseThrow(() -> new NotFoundException("Price not found"));
    if (pricing.getEffectiveTo() != null) {
      throw new BadRequestException("This price has already ended.");
    }
    pricing.setEffectiveTo(Instant.now());
    historyService.changed("cloth_type", pricing.getClothingType().getId(), "price_" + pricing.getServiceCategory().getCode(),
        pricing.getPrice(), null, reason);
  }
}
