package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.common.ApiMessage;
import com.ironman.dto.order.GiveStopsRequest;
import com.ironman.dto.order.OpenDayResponse;
import com.ironman.dto.order.PlanResponse;
import com.ironman.service.StopService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The planning page of the office. */
@RestController
@RequestMapping("/api/v1/admin/stops")
@RequiredArgsConstructor
@Needs(Right.PLAN_WORK)
public class AdminStopController {
  private final StopService stopService;

  /** @param day empty: today */
  @GetMapping
  public PlanResponse plan(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
    return stopService.plan(day);
  }

  /** Days after today with visits that nobody has yet, the next one first. */
  @GetMapping("/nobody")
  public List<OpenDayResponse> withoutAMan() {
    return stopService.withoutAMan();
  }

  @PutMapping("/delivery-man")
  public ApiMessage give(@Valid @RequestBody GiveStopsRequest request) {
    stopService.give(request);
    return new ApiMessage("Saved. The delivery men know it");
  }
}
