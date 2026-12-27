package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.pricing.ClothTypeRequest;
import com.ironman.dto.pricing.ClothTypeResponse;
import com.ironman.dto.pricing.ClothingTypeResponse;
import com.ironman.dto.pricing.PriceHistoryResponse;
import com.ironman.dto.pricing.PricingResponse;
import com.ironman.dto.pricing.PricingUpdateRequest;
import com.ironman.dto.pricing.ServiceCategoryResponse;
import com.ironman.dto.pricing.ServiceRequest;
import com.ironman.dto.pricing.ServiceResponse;
import com.ironman.model.ClothingType;
import com.ironman.model.PartKind;
import com.ironman.model.ServiceCategory;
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

  /** For the office, with the ones that are not offered any more. */
  @Transactional(readOnly = true)
  public List<ClothTypeResponse> clothTypes() {
    return clothingTypeRepository.findAllByOrderByDisplayOrderAscNameAsc().stream().map(ClothTypeResponse::from).toList();
  }

  /** A new cloth type can be booked as soon as it has a price. */
  @Transactional
  public List<ClothTypeResponse> saveClothType(UUID id, ClothTypeRequest request) {
    ClothingType type = id == null ? new ClothingType() : clothingTypeRepository.findById(id).orElseThrow(() -> new NotFoundException("Clothing type not found"));
    if (clothingTypeRepository.existsWithName(request.name().trim(), request.nameBn().trim(), id == null ? new UUID(0, 0) : id)) {
      throw new BadRequestException("There is a cloth type with this name already.");
    }
    Object[] before = {type.getName(), type.getNameBn(), id == null ? null : type.isAlwaysPhoto(), id == null ? null : type.isActive()};
    type.setName(request.name().trim());
    type.setNameBn(request.nameBn().trim());
    type.setAlwaysPhoto(request.alwaysPhoto());
    type.setActive(request.offered());
    type.setDisplayOrder(request.displayOrder());
    clothingTypeRepository.saveAndFlush(type);
    Object[] after = {type.getName(), type.getNameBn(), type.isAlwaysPhoto(), type.isActive()};
    String[] what = {"name", "name_bn", "always_photo", "offered"};
    for (int i = 0; i < what.length; i++) {
      historyService.changedIfOther("cloth_type", type.getId(), what[i], before[i], after[i], request.reason());
    }
    return clothTypes();
  }

  /** For the office, with the ones that are switched off. */
  @Transactional(readOnly = true)
  public List<ServiceResponse> services() {
    return serviceCategoryRepository.findAllByOrderByDisplayOrderAscNameAsc().stream().map(ServiceResponse::from).toList();
  }

  /**
   * A new service can be booked as soon as it has a price. What happens with it in the shop is chosen only once: orders in work go by it.
   * How long it takes the shift lead changes later, see {@link LimitsService}.
   */
  @Transactional
  public List<ServiceResponse> saveService(UUID id, ServiceRequest request) {
    ServiceCategory service = id == null ? new ServiceCategory() : serviceCategoryRepository.findById(id).orElseThrow(() -> new NotFoundException("Service not found"));
    if (serviceCategoryRepository.existsWithName(request.name().trim(), request.nameBn().trim(), id == null ? new UUID(0, 0) : id)) {
      throw new BadRequestException("There is a service with this name already.");
    }
    if (id == null) {
      if (request.part() == null || request.days() == null) {
        throw new BadRequestException("Please choose what happens with it in the shop, and how many days it takes.");
      }
      if (!request.needsCleaning() && !request.needsIroning()) {
        throw new BadRequestException("Please choose cleaning, ironing or both.");
      }
      if (request.part() == PartKind.dry_cleaning && !request.needsCleaning()) {
        throw new BadRequestException("Dry cleaning always needs the cleaning.");
      }
      service.setCode(codeFor(request.name()));
      service.setPart(request.part());
      service.setNeedsCleaning(request.needsCleaning());
      service.setNeedsIroning(request.needsIroning());
      service.setServiceDays(request.days());
      service.setSameDayHours(request.sameDayHours() == null || request.sameDayHours() == 0 ? null : request.sameDayHours());
    }
    Object[] before = {service.getName(), service.getNameBn(), service.getDescription(), service.getDescriptionBn(), id == null ? null : service.getIcon(), id == null ? null : service.isActive()};
    service.setName(request.name().trim());
    service.setNameBn(request.nameBn().trim());
    service.setDescription(textOf(request.description()));
    service.setDescriptionBn(textOf(request.descriptionBn()));
    service.setIcon(request.icon());
    service.setActive(request.offered());
    service.setDisplayOrder(request.displayOrder());
    serviceCategoryRepository.saveAndFlush(service);
    Object[] after = {service.getName(), service.getNameBn(), service.getDescription(), service.getDescriptionBn(), service.getIcon(), service.isActive()};
    String[] what = {"name", "name_bn", "description", "description_bn", "icon", "offered"};
    for (int i = 0; i < what.length; i++) {
      historyService.changedIfOther("service", service.getId(), what[i], before[i], after[i], request.reason());
    }
    return services();
  }

  private String codeFor(String name) {
    String word = ListService.codeOf(name);
    String code = word;
    for (int i = 2; serviceCategoryRepository.existsByCode(code); i++) {
      code = word + "_" + i;
    }
    return code;
  }

  private static String textOf(String typed) {
    return typed == null || typed.isBlank() ? null : typed.trim();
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
