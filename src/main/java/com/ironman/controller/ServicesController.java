package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.identity.PolicyResponse;
import com.ironman.dto.identity.ShopResponse;
import com.ironman.dto.landing.LandingResponse;
import com.ironman.dto.pricing.AreaResponse;
import com.ironman.dto.pricing.ClothingTypeResponse;
import com.ironman.dto.pricing.DayResponse;
import com.ironman.dto.pricing.PricingResponse;
import com.ironman.dto.pricing.ServiceCategoryResponse;
import com.ironman.dto.pricing.ShopNumbersResponse;
import com.ironman.service.Brand;
import com.ironman.service.LandingService;
import com.ironman.service.PricingService;
import com.ironman.service.SettingsService;
import com.ironman.service.ShopFaceService;
import com.ironman.service.SlotService;
import java.time.Duration;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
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
  private final Brand brand;
  private final LandingService landingService;
  private final ShopFaceService shopFaceService;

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
    return ShopNumbersResponse.from(settingsService.numbers(), brand.website());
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

  /** The name, the logo, the colours and the own texts of the shop. */
  @GetMapping("/shop")
  public ShopResponse shop() {
    return shopFaceService.shop();
  }

  /** @param name terms, privacy or refund */
  @GetMapping("/policies/{name}")
  public PolicyResponse policy(@PathVariable String name) {
    return shopFaceService.policy(name);
  }

  /** A logo never changes, so a phone loads it only once. */
  @GetMapping("/shop/logos/{id}")
  public ResponseEntity<byte[]> logo(@PathVariable UUID id) {
    return ResponseEntity.ok().contentType(MediaType.IMAGE_PNG).cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
        .header("X-Content-Type-Options", "nosniff").body(shopFaceService.logo(id));
  }

  /** What stands at the top of the landing page, and the notices, promotions and sales of today. */
  @GetMapping("/landing")
  public LandingResponse landing() {
    return landingService.landing();
  }

  /** A picture of the landing page. It never changes, so a phone loads it only once. */
  @GetMapping("/landing/pictures/{id}")
  public ResponseEntity<byte[]> landingPicture(@PathVariable UUID id) {
    return ResponseEntity.ok().contentType(MediaType.IMAGE_JPEG).cacheControl(CacheControl.maxAge(Duration.ofDays(365)).cachePublic().immutable())
        .header("X-Content-Type-Options", "nosniff").body(landingService.picture(id));
  }
}
