package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.shop.CorrectCheckRequest;
import com.ironman.dto.shop.IroningCountResponse;
import com.ironman.dto.shop.IroningRateRequest;
import com.ironman.dto.shop.IroningRateResponse;
import com.ironman.service.IroningService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The count of the ironers, which is also their pay. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class IroningController {
  private final IroningService ironingService;

  /** @param from empty: the first of this month */
  @Needs(Right.IRON)
  @GetMapping("/shop/my-count")
  public IroningCountResponse mine(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate until) {
    return ironingService.mine(from, until);
  }

  @Needs(Right.IRON)
  @GetMapping("/shop/my-count/day")
  public List<IroningCountResponse.Check> myDay(@RequestParam(required = false) LocalDate day) {
    return ironingService.ofDay(null, day);
  }

  @Needs(Right.SEE_IRONING)
  @GetMapping("/shop/ironing")
  public List<IroningCountResponse> all(@RequestParam(required = false) LocalDate from, @RequestParam(required = false) LocalDate until) {
    return ironingService.all(from, until);
  }

  @Needs(Right.SEE_IRONING)
  @GetMapping("/shop/ironing/{ironerId}")
  public List<IroningCountResponse.Check> day(@PathVariable UUID ironerId, @RequestParam(required = false) LocalDate day) {
    return ironingService.ofDay(ironerId, day);
  }

  /** Another one has ironed it, or it was not the ironer's fault. */
  @Needs(Right.PACK)
  @PostMapping("/shop/ironing/checks/{id}/correct")
  public ApiMessage correct(@PathVariable long id, @Valid @RequestBody CorrectCheckRequest request) {
    ironingService.correct(id, request);
    return new ApiMessage("Corrected");
  }

  @Needs(Right.SEE_PAY)
  @GetMapping("/admin/ironing-rates")
  public List<IroningRateResponse> rates() {
    return ironingService.rates();
  }

  @Needs(Right.IRONING_RATES)
  @PutMapping("/admin/ironing-rates/{clothingTypeId}")
  public List<IroningRateResponse> setRate(@PathVariable UUID clothingTypeId, @Valid @RequestBody IroningRateRequest request) {
    return ironingService.setRate(clothingTypeId, request);
  }
}
