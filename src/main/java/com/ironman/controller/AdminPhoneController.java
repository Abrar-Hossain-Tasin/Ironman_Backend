package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.delivery.PhonesResponse;
import com.ironman.service.LateTapService;
import com.ironman.service.PhoneService;
import jakarta.validation.Valid;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The phones of the delivery men, and the taps that came too late. */
@RestController
@RequestMapping("/api/v1/admin/phones")
@RequiredArgsConstructor
@Needs(Right.PLAN_WORK)
public class AdminPhoneController {
  private final PhoneService phoneService;
  private final LateTapService lateTapService;

  @GetMapping
  public PhonesResponse phones() {
    return phoneService.phones();
  }

  @PutMapping("/taps/{id}/settle")
  public ApiMessage settle(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    lateTapService.settle(id, request.reason());
    return new ApiMessage("Settled");
  }
}
