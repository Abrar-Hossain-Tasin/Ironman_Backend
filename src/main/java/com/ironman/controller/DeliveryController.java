package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.location.LocationResponse;
import com.ironman.dto.location.LocationUpdateRequest;
import com.ironman.service.LocationService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/delivery")
@RequiredArgsConstructor
@Needs(Right.DELIVER)
public class DeliveryController {
  private final LocationService locationService;

  /** Where the delivery man is now. */
  @PostMapping("/location")
  public LocationResponse updateLocation(@Valid @RequestBody LocationUpdateRequest request) {
    return locationService.updateMyLocation(request);
  }
}
