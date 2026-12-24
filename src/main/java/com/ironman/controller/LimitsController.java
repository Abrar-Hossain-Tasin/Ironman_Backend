package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.pricing.DayLimitRequest;
import com.ironman.dto.pricing.LimitsResponse;
import com.ironman.dto.pricing.ServiceDaysRequest;
import com.ironman.dto.pricing.UsualLimitRequest;
import com.ironman.service.LimitsService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** How much the shop can finish. Customers can book only what still fits. */
@RestController
@RequestMapping("/api/v1/shop/limits")
@RequiredArgsConstructor
@Needs(Right.LIMITS)
public class LimitsController {
  private final LimitsService limitsService;

  @GetMapping
  public LimitsResponse limits() {
    return limitsService.limits();
  }

  @PutMapping("/usual")
  public LimitsResponse changeUsual(@Valid @RequestBody UsualLimitRequest request) {
    return limitsService.changeUsual(request);
  }

  @PutMapping("/days/{day}")
  public LimitsResponse changeDay(@PathVariable LocalDate day, @Valid @RequestBody DayLimitRequest request) {
    return limitsService.changeDay(day, request);
  }

  @PutMapping("/services/{id}")
  public LimitsResponse changeService(@PathVariable UUID id, @Valid @RequestBody ServiceDaysRequest request) {
    return limitsService.changeService(id, request.days(), request.reason());
  }
}
