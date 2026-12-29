package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.location.WayResponse;
import com.ironman.dto.location.WayRuleRequest;
import com.ironman.dto.location.WaysResponse;
import com.ironman.service.WayService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** Where the delivery men were, and who may see it. */
@RestController
@RequestMapping("/api/v1/admin/ways")
@RequiredArgsConstructor
public class AdminWayController {
  private final WayService wayService;

  /** @param day empty: today */
  @GetMapping
  @Needs(Right.SEE_WAYS)
  public WaysResponse day(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
    return wayService.day(day);
  }

  @GetMapping("/{deliveryMan}")
  @Needs(Right.SEE_WAYS)
  public WayResponse way(@PathVariable UUID deliveryMan, @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
    return wayService.way(deliveryMan, day);
  }

  @PutMapping("/rule")
  @Needs(Right.SHOP_NUMBERS)
  public WaysResponse changeRule(@Valid @RequestBody WayRuleRequest request) {
    return wayService.changeRule(request);
  }
}
