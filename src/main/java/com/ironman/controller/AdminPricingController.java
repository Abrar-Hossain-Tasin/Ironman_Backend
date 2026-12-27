package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.pricing.ClothTypeRequest;
import com.ironman.dto.pricing.ClothTypeResponse;
import com.ironman.dto.pricing.PriceHistoryResponse;
import com.ironman.dto.pricing.PricingResponse;
import com.ironman.dto.pricing.PricingUpdateRequest;
import com.ironman.dto.pricing.ServiceRequest;
import com.ironman.dto.pricing.ServiceResponse;
import com.ironman.service.PricingService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/admin/pricing")
@RequiredArgsConstructor
@Needs(Right.PRICES)
public class AdminPricingController {
  private final PricingService pricingService;

  @PostMapping
  public PricingResponse setPrice(@Valid @RequestBody PricingUpdateRequest request) {
    return pricingService.setPrice(request);
  }

  @GetMapping("/clothes")
  public List<ClothTypeResponse> clothes() {
    return pricingService.clothTypes();
  }

  @PostMapping("/clothes")
  public List<ClothTypeResponse> addClothes(@Valid @RequestBody ClothTypeRequest request) {
    return pricingService.saveClothType(null, request);
  }

  @PutMapping("/clothes/{id}")
  public List<ClothTypeResponse> changeClothes(@PathVariable UUID id, @Valid @RequestBody ClothTypeRequest request) {
    return pricingService.saveClothType(id, request);
  }

  @GetMapping("/services")
  public List<ServiceResponse> services() {
    return pricingService.services();
  }

  @PostMapping("/services")
  public List<ServiceResponse> addService(@Valid @RequestBody ServiceRequest request) {
    return pricingService.saveService(null, request);
  }

  @PutMapping("/services/{id}")
  public List<ServiceResponse> changeService(@PathVariable UUID id, @Valid @RequestBody ServiceRequest request) {
    return pricingService.saveService(id, request);
  }

  @GetMapping("/history")
  public List<PriceHistoryResponse> history() {
    return pricingService.history();
  }

  @PutMapping("/{id}/end")
  public ApiMessage end(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    pricingService.endPrice(id, request.reason().trim());
    return new ApiMessage("This is no longer offered");
  }
}
