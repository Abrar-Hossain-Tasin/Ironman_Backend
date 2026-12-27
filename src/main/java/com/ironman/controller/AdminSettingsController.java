package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.pricing.AreaRequest;
import com.ironman.dto.pricing.AreasResponse;
import com.ironman.dto.pricing.NumbersRequest;
import com.ironman.dto.pricing.NumbersResponse;
import com.ironman.dto.pricing.WindowRequest;
import com.ironman.service.SettingsService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Where the shop goes to, when, and its numbers. */
@RestController
@RequestMapping("/api/v1/admin")
@RequiredArgsConstructor
public class AdminSettingsController {
  private final SettingsService settingsService;

  @Needs(Right.AREAS)
  @GetMapping("/areas")
  public AreasResponse areas() {
    return settingsService.areasAndWindows();
  }

  @Needs(Right.AREAS)
  @PostMapping("/areas")
  public AreasResponse addArea(@Valid @RequestBody AreaRequest request) {
    return settingsService.saveArea(null, request);
  }

  @Needs(Right.AREAS)
  @PutMapping("/areas/{id}")
  public AreasResponse changeArea(@PathVariable UUID id, @Valid @RequestBody AreaRequest request) {
    return settingsService.saveArea(id, request);
  }

  @Needs(Right.AREAS)
  @PostMapping("/windows")
  public AreasResponse addWindow(@Valid @RequestBody WindowRequest request) {
    return settingsService.addWindow(request);
  }

  @Needs(Right.AREAS)
  @PutMapping("/windows/{id}")
  public AreasResponse changeWindow(@PathVariable int id, @Valid @RequestBody WindowRequest request) {
    return settingsService.saveWindow(id, request);
  }

  @Needs(Right.PRICES)
  @GetMapping("/numbers")
  public NumbersResponse numbers() {
    return settingsService.numbersForTheOffice();
  }

  @Needs(Right.PRICES)
  @PutMapping("/numbers")
  public NumbersResponse changeNumbers(@Valid @RequestBody NumbersRequest request) {
    return settingsService.changeNumbers(request);
  }
}
