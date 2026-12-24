package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.shop.BagResponse;
import com.ironman.service.ShopFloorService;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The work in the shop. */
@RestController
@RequestMapping("/api/v1/shop")
@RequiredArgsConstructor
@Needs(Right.LEAD_SHOP)
public class ShopController {
  private final ShopFloorService shopFloorService;

  /** Bags that are with a delivery man. */
  @GetMapping("/bags")
  public List<BagResponse> bags() {
    return shopFloorService.bags();
  }

  /** The shift lead takes a bag from the delivery man, without opening it. */
  @PostMapping("/bags/{number}/receive")
  public BagResponse receive(@PathVariable String number) {
    return shopFloorService.receive(number);
  }
}
