package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.pricing.AreaResponse;
import com.ironman.dto.pricing.ClothingTypeResponse;
import com.ironman.dto.pricing.DayResponse;
import com.ironman.dto.pricing.PricingResponse;
import com.ironman.dto.pricing.ServiceCategoryResponse;
import com.ironman.dto.pricing.ShopNumbersResponse;
import com.ironman.service.PricingService;
import com.ironman.service.SettingsService;
import com.ironman.service.SlotService;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/services")
@RequiredArgsConstructor
@Needs(Right.OPEN)
public class ServicesController {
  private final PricingService pricingService;
  private final SlotService slotService;
  private final SettingsService settingsService;

  @GetMapping("/categories")
  public List<ServiceCategoryResponse> categories() {
    return pricingService.activeCategories();
  }

  @GetMapping("/clothing-types")
  public List<ClothingTypeResponse> clothingTypes() {
    return pricingService.activeClothingTypes();
  }

  @GetMapping("/pricing")
  public List<PricingResponse> pricing() {
    return pricingService.currentPricing();
  }

  @GetMapping("/pricing/{categoryId}/{clothingTypeId}")
  public PricingResponse pricingCell(@PathVariable UUID categoryId, @PathVariable UUID clothingTypeId) {
    return pricingService.currentPrice(categoryId, clothingTypeId);
  }

  /** Where the shop comes to. */
  @GetMapping("/areas")
  public List<AreaResponse> areas() {
    return settingsService.areas();
  }

  /** The delivery charge, the bKash number and the phone number of the shop. */
  @GetMapping("/numbers")
  public ShopNumbersResponse numbers() {
    return ShopNumbersResponse.from(settingsService.numbers());
  }

  /**
   * The next days: open or not, and how much room they have.
   *
   * @param from empty: today
   */
  @GetMapping("/slots")
  public List<DayResponse> slots(
      @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
      @RequestParam(defaultValue = "14") int days) {
    return slotService.days(from, days);
  }
}
