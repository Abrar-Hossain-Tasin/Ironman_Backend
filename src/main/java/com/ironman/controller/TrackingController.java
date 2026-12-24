package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.order.PublicTrackingResponse;
import com.ironman.service.OrderService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/tracking")
@RequiredArgsConstructor
@Needs(Right.OPEN)
public class TrackingController {
  private final OrderService orderService;

  /** @param phone the last four digits of the customer's phone number */
  @GetMapping("/{orderNumber}")
  public List<PublicTrackingResponse> byOrderNumber(@PathVariable String orderNumber,
                                                    @RequestParam(defaultValue = "") String phone) {
    return orderService.publicTracking(orderNumber, phone);
  }
}
