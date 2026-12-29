package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.delivery.CountRequest;
import com.ironman.dto.delivery.DoorStopResponse;
import com.ironman.dto.delivery.HandoverRequest;
import com.ironman.dto.delivery.MyDayResponse;
import com.ironman.dto.delivery.NobodyHomeRequest;
import com.ironman.dto.delivery.TapRequest;
import com.ironman.dto.location.BlockedRequest;
import com.ironman.dto.location.DayKeyResponse;
import com.ironman.dto.location.LocationResponse;
import com.ironman.dto.location.LocationUpdateRequest;
import com.ironman.dto.location.PlaceKeyRequest;
import com.ironman.dto.location.PlaceKeyResponse;
import com.ironman.service.DoorService;
import com.ironman.service.LateTapService;
import com.ironman.service.LocationService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/delivery")
@RequiredArgsConstructor
@Needs(Right.DELIVER)
public class DeliveryController {
  private final LocationService locationService;
  private final DoorService doorService;
  private final LateTapService lateTaps;

  /** @param day a later day. Empty: today, with everything that is left over */
  @GetMapping("/stops")
  public MyDayResponse stops(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate day) {
    return doorService.myDay(day);
  }

  @GetMapping("/stops/{id}")
  public DoorStopResponse stop(@PathVariable UUID id) {
    return doorService.myStop(id);
  }

  @PostMapping("/stops/{id}/on-my-way")
  public DoorStopResponse onMyWay(@PathVariable UUID id, @Valid @RequestBody TapRequest request) {
    return lateTaps.take("on_my_way", id, request.tap(), request, () -> doorService.onMyWay(id, request));
  }

  @PostMapping("/stops/{id}/arrived")
  public DoorStopResponse arrived(@PathVariable UUID id, @Valid @RequestBody TapRequest request) {
    return lateTaps.take("arrived", id, request.tap(), request, () -> doorService.arrived(id, request));
  }

  /** He tapped at the wrong visit, or too early. */
  @PostMapping("/stops/{id}/one-step-back")
  public DoorStopResponse oneStepBack(@PathVariable UUID id, @Valid @RequestBody TapRequest request) {
    return lateTaps.take("one_step_back", id, request.tap(), request, () -> doorService.oneStepBack(id, request));
  }

  @PostMapping("/stops/{id}/nobody-home")
  public DoorStopResponse nobodyHome(@PathVariable UUID id, @Valid @RequestBody NobodyHomeRequest request) {
    return lateTaps.take("nobody_home", id, request.tap(), request, () -> doorService.nobodyHome(id, request));
  }

  @PostMapping("/stops/{id}/count")
  public DoorStopResponse count(@PathVariable UUID id, @Valid @RequestBody CountRequest request) {
    return lateTaps.take("door_count", id, request.tap(), request, () -> doorService.count(id, request));
  }

  @PostMapping("/stops/{id}/handover")
  public DoorStopResponse handOver(@PathVariable UUID id, @Valid @RequestBody HandoverRequest request) {
    return lateTaps.take("handover", id, request.tap(), request, () -> doorService.handOver(id, request));
  }

  @PostMapping("/stops/{id}/not-paid")
  public DoorStopResponse notPaid(@PathVariable UUID id, @Valid @RequestBody TapRequest request) {
    return lateTaps.take("not_paid", id, request.tap(), request, () -> doorService.notPaid(id, request));
  }

  /** Where the delivery man is now. */
  @PostMapping("/location")
  public LocationResponse updateLocation(@Valid @RequestBody LocationUpdateRequest request) {
    return locationService.updateMyLocation(request);
  }

  /** What the owner has decided for the whole day, with the key for the phone during the working hours. */
  @PostMapping("/location/day-key")
  public DayKeyResponse dayKey() {
    return locationService.dayKeyForMyPhone();
  }

  /** The browser or the phone gives no place. */
  @PostMapping("/location/blocked")
  @ResponseStatus(HttpStatus.NO_CONTENT)
  public void blocked(@Valid @RequestBody BlockedRequest request) {
    locationService.blocked(request.reason());
  }

  /** For the app, which goes on while the phone is in his pocket. */
  @PostMapping("/location/key")
  public PlaceKeyResponse placeKey(@Valid @RequestBody PlaceKeyRequest request) {
    return locationService.keyForMyPhone(request.orderId());
  }
}
