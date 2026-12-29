package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.location.BlockedRequest;
import com.ironman.dto.location.LaterPlacesRequest;
import com.ironman.dto.location.LocationResponse;
import com.ironman.dto.location.LocationUpdateRequest;
import com.ironman.dto.location.PlaceRequest;
import com.ironman.service.LocationService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

@RestController
@RequestMapping("/api/v1/location")
@RequiredArgsConstructor
public class LocationController {

    private final LocationService locationService;

    // Delivery man pushes GPS position every ~5 seconds
    @PostMapping("/me")
    @Needs(Right.DELIVER)
    public LocationResponse updateMyLocation(
            @Valid @RequestBody LocationUpdateRequest request) {
        return locationService.updateMyLocation(request);
    }

    // The app of a delivery man, while the phone is in his pocket. Who he is stands in the key, see LocationService
    @PostMapping("/by-key")
    @Needs(Right.OPEN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void updateWithKey(@RequestHeader(HttpHeaders.AUTHORIZATION) String key, @Valid @RequestBody PlaceRequest place) {
        locationService.updateWithKey(key.replaceFirst("^Bearer ", ""), place);
    }

    // Where he was while the phone had no internet
    @PostMapping("/by-key/later")
    @Needs(Right.OPEN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void laterWithKey(@RequestHeader(HttpHeaders.AUTHORIZATION) String key, @Valid @RequestBody LaterPlacesRequest request) {
        locationService.laterWithKey(key.replaceFirst("^Bearer ", ""), request.places());
    }

    // The location of the phone was switched off while it was in his pocket
    @PostMapping("/by-key/blocked")
    @Needs(Right.OPEN)
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void blockedWithKey(@RequestHeader(HttpHeaders.AUTHORIZATION) String key, @Valid @RequestBody BlockedRequest request) {
        locationService.blockedWithKey(key.replaceFirst("^Bearer ", ""), request.reason());
    }

    // Admin sees all delivery agents on a map
    @GetMapping("/all")
    @Needs(Right.PLAN_WORK)
    public List<LocationResponse> allLocations() {
        return locationService.allLocations();
    }

    // Admin or customer polls last known location for one order
    @GetMapping("/orders/{orderId}")
    @Needs(Right.FOLLOW_DELIVERY)
    public LocationResponse locationForOrder(@PathVariable UUID orderId) {
        return locationService.locationForOrder(orderId);
    }

    // Real-time SSE stream — browser subscribes once, gets pushed updates
    @GetMapping(value = "/orders/{orderId}/stream",
            produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @Needs(Right.FOLLOW_DELIVERY)
    public ResponseEntity<SseEmitter> streamOrderLocation(@PathVariable UUID orderId) {
        // Packed or collected by a server in between, the next place would only arrive when there are many of them
        return ResponseEntity.ok()
                .cacheControl(CacheControl.noStore().noTransform())
                .header("X-Accel-Buffering", "no")
                .body(locationService.subscribeToOrder(orderId));
    }
}