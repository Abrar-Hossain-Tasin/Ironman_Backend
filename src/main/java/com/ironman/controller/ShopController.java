package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.shop.BagResponse;
import com.ironman.dto.shop.BoardResponse;
import com.ironman.dto.shop.CheckRequest;
import com.ironman.dto.shop.HandOutRequest;
import com.ironman.dto.shop.IronerRequest;
import com.ironman.dto.shop.OpenBagRequest;
import com.ironman.dto.shop.ParcelResponse;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.dto.shop.StepRequest;
import com.ironman.dto.shop.TakeBackRequest;
import com.ironman.service.ParcelService;
import com.ironman.service.PieceService;
import com.ironman.service.ShopFloorService;
import jakarta.validation.Valid;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** The work in the shop. */
@RestController
@RequestMapping("/api/v1/shop")
@RequiredArgsConstructor
public class ShopController {
  private final ShopFloorService shopFloorService;
  private final PieceService pieceService;
  private final ParcelService parcelService;

  // ── The shift lead ───────────────────────────────────────────────────────────

  /** Bags that are with a delivery man. */
  @Needs(Right.LEAD_SHOP)
  @GetMapping("/bags")
  public List<BagResponse> bags() {
    return shopFloorService.bags();
  }

  /** The shift lead takes a bag from the delivery man, without opening it. */
  @Needs(Right.LEAD_SHOP)
  @PostMapping("/bags/{number}/receive")
  public BagResponse receive(@PathVariable String number) {
    return shopFloorService.receive(number);
  }

  @Needs(Right.LEAD_SHOP)
  @GetMapping("/board")
  public BoardResponse board() {
    return shopFloorService.board();
  }

  /** The bag is opened and counted again. */
  @Needs(Right.LEAD_SHOP)
  @PostMapping("/orders/{id}/pieces")
  public ShopOrderResponse open(@PathVariable UUID id, @Valid @RequestBody OpenBagRequest request) {
    return pieceService.open(id, request);
  }

  @Needs(Right.LEAD_SHOP)
  @PostMapping("/parts/{id}/next")
  public ShopOrderResponse next(@PathVariable UUID id, @Valid @RequestBody StepRequest request) {
    return shopFloorService.next(id, request);
  }

  @Needs(Right.LEAD_SHOP)
  @PostMapping("/parts/{id}/back")
  public ShopOrderResponse back(@PathVariable UUID id, @Valid @RequestBody StepRequest request) {
    return shopFloorService.back(id, request);
  }

  @Needs(Right.LEAD_SHOP)
  @PutMapping("/parts/{id}/ironer")
  public ShopOrderResponse giveToIroner(@PathVariable UUID id, @Valid @RequestBody IronerRequest request) {
    return shopFloorService.giveToIroner(id, request);
  }

  // ── The ironer ───────────────────────────────────────────────────────────────

  @Needs(Right.IRON)
  @GetMapping("/my-work")
  public List<ShopOrderResponse> myWork() {
    return shopFloorService.myIroning();
  }

  @Needs(Right.IRON)
  @PostMapping("/parts/{id}/ironed")
  public ShopOrderResponse ironed(@PathVariable UUID id) {
    return shopFloorService.ironed(id);
  }

  // ── The packer ───────────────────────────────────────────────────────────────

  @Needs(Right.PACK)
  @GetMapping("/checks")
  public List<ShopOrderResponse> checks() {
    return pieceService.checks();
  }

  /** Which pieces are there, and if the part is ready. */
  @Needs(Right.PACK)
  @PostMapping("/parts/{id}/check")
  public ShopOrderResponse check(@PathVariable UUID id, @Valid @RequestBody CheckRequest request) {
    return pieceService.check(id, request);
  }

  @Needs(Right.PACK)
  @PostMapping("/pieces/{id}/missing")
  public ShopOrderResponse missing(@PathVariable UUID id) {
    return pieceService.missing(id);
  }

  @Needs(Right.PACK)
  @PostMapping("/pieces/{id}/found")
  public ShopOrderResponse found(@PathVariable UUID id) {
    return pieceService.found(id);
  }

  /** Packed parcels, in the shop and with the delivery men. */
  @Needs(Right.PACK)
  @GetMapping("/parcels")
  public List<ParcelResponse> parcels() {
    return parcelService.parcels();
  }

  @Needs(Right.PACK)
  @PostMapping("/orders/{id}/hand-out")
  public ParcelResponse handOut(@PathVariable UUID id, @Valid @RequestBody HandOutRequest request) {
    return parcelService.handOut(id, request);
  }

  @Needs(Right.PACK)
  @PostMapping("/orders/{id}/take-back")
  public ParcelResponse takeBack(@PathVariable UUID id, @Valid @RequestBody TakeBackRequest request) {
    return parcelService.takeBack(id, request);
  }
}
