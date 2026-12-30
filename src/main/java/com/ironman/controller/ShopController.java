package com.ironman.controller;

import com.ironman.dto.shop.JustDoneResponse;
import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.shop.BagResponse;
import com.ironman.dto.shop.BoardResponse;
import com.ironman.dto.shop.CheckRequest;
import com.ironman.dto.shop.ConditionRequest;
import com.ironman.dto.shop.HandOutRequest;
import com.ironman.dto.shop.IronerRequest;
import com.ironman.dto.shop.OpenBagRequest;
import com.ironman.dto.shop.ParcelResponse;
import com.ironman.dto.shop.PieceDoneRequest;
import com.ironman.dto.shop.PlacesResponse;
import com.ironman.dto.shop.SendBackRequest;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.dto.shop.SinglePieceResponse;
import com.ironman.dto.shop.StepRequest;
import com.ironman.dto.shop.TagRequest;
import com.ironman.dto.shop.WrongTapResponse;
import com.ironman.dto.shop.TaggedPieceResponse;
import com.ironman.dto.shop.TakeBackRequest;
import com.ironman.dto.shop.TextRequest;
import com.ironman.service.ConditionService;
import com.ironman.service.ParcelService;
import com.ironman.service.PieceService;
import com.ironman.service.StopWorkService;
import com.ironman.dto.shop.FinishedRequest;
import com.ironman.dto.shop.FoundOrderResponse;
import com.ironman.service.ShopFloorService;
import jakarta.validation.Valid;
import java.io.IOException;
import java.time.Instant;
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
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

/** The work in the shop. */
@RestController
@RequestMapping("/api/v1/shop")
@RequiredArgsConstructor
public class ShopController {
  private final ShopFloorService shopFloorService;
  private final PieceService pieceService;
  private final StopWorkService stopWorkService;
  private final ConditionService conditionService;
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

  /** For a moment after a wrong tap on "Received". */
  @Needs(Right.LEAD_SHOP)
  @GetMapping("/bags/just-received")
  public List<WrongTapResponse> justReceived() {
    return shopFloorService.justReceived();
  }

  @Needs(Right.LEAD_SHOP)
  @PostMapping("/orders/{id}/received/undo")
  public BagResponse notReceived(@PathVariable UUID id) {
    return shopFloorService.notReceived(id);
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

  /** For a moment after a wrong count at the opening. */
  @Needs(Right.LEAD_SHOP)
  @GetMapping("/orders/just-opened")
  public List<WrongTapResponse> justOpened() {
    return pieceService.justOpened();
  }

  @Needs(Right.LEAD_SHOP)
  @PostMapping("/orders/{id}/pieces/undo")
  public ShopOrderResponse notOpened(@PathVariable UUID id) {
    return pieceService.notOpened(id);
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

  // ── Single pieces ────────────────────────────────────────────────────────────

  /** What waits for an answer, comes back from the packer, or follows after the parcel. */
  @Needs(Right.SHOP_WORK)
  @GetMapping("/single-pieces")
  public List<SinglePieceResponse> singlePieces() {
    return pieceService.singlePieces();
  }

  @Needs(Right.SHOP_WORK)
  @GetMapping("/ironers")
  public List<BoardResponse.Ironer> ironers() {
    return shopFloorService.ironers();
  }

  @Needs(Right.FINISH_PIECE)
  @PostMapping("/pieces/{id}/done")
  public ShopOrderResponse done(@PathVariable UUID id, @Valid @RequestBody PieceDoneRequest request) {
    return pieceService.done(id, request);
  }

  /** For a moment after a wrong tap on a single piece. */
  @Needs(Right.FINISH_PIECE)
  @GetMapping("/single-pieces/just-done")
  public List<WrongTapResponse> justDone() {
    return pieceService.justDone();
  }

  @Needs(Right.FINISH_PIECE)
  @PostMapping("/pieces/{id}/done/undo")
  public ShopOrderResponse notDone(@PathVariable UUID id) {
    return pieceService.notDone(id);
  }

  /** Whose is this? The number stands on the tag. */
  @Needs(Right.SHOP_WORK)
  @GetMapping("/tags/{number}")
  public TaggedPieceResponse findByTag(@PathVariable int number) {
    return pieceService.findByTag(number);
  }

  /** One piece by itself. Ironers and washers only what is on their own list. */
  @Needs(Right.SHOP_WORK)
  @GetMapping("/pieces/{id}")
  public TaggedPieceResponse piece(@PathVariable UUID id) {
    return pieceService.one(id);
  }

  /** Where is order 14? The last digits are enough. */
  @Needs(Right.SHOP_WORK)
  @GetMapping("/orders")
  public List<FoundOrderResponse> find(@RequestParam String number) {
    return shopFloorService.find(number);
  }

  /** How far an order is that the customer wants to cancel. */
  @Needs(Right.LEAD_SHOP)
  @PostMapping("/orders/{id}/finished")
  public ShopOrderResponse finished(@PathVariable UUID id, @Valid @RequestBody FinishedRequest request) {
    return stopWorkService.count(id, request);
  }

  @Needs(Right.LEAD_SHOP)
  @PutMapping("/pieces/{id}/tag")
  public ShopOrderResponse changeTag(@PathVariable UUID id, @Valid @RequestBody TagRequest request) {
    return pieceService.changeTag(id, request.number());
  }

  /** Before the work by the stain expert or the shift lead, later by everybody who finds something. */
  @Needs(Right.SHOP_WORK)
  @PostMapping("/pieces/{id}/condition")
  public ShopOrderResponse record(@PathVariable UUID id, @Valid @RequestBody ConditionRequest request) {
    return conditionService.record(id, request);
  }

  @Needs(Right.SHOP_WORK)
  @PostMapping("/pieces/{id}/photos")
  public ShopOrderResponse addPhoto(@PathVariable UUID id, @RequestPart MultipartFile file, @RequestParam(required = false) Instant takenAt) throws IOException {
    return conditionService.addPhoto(id, file.getBytes(), takenAt);
  }

  @Needs(Right.SHOP_WORK)
  @PostMapping("/pieces/{id}/condition/{conditionId}/wrong")
  public ShopOrderResponse strikeCondition(@PathVariable UUID id, @PathVariable UUID conditionId) {
    return conditionService.strikeCondition(id, conditionId);
  }

  @Needs(Right.SHOP_WORK)
  @PostMapping("/pieces/{id}/photos/{photoId}/wrong")
  public ShopOrderResponse strikePhoto(@PathVariable UUID id, @PathVariable UUID photoId) {
    return conditionService.strikePhoto(id, photoId);
  }

  /** What is still to be looked at, and what is in the cleaning now. */
  @Needs(Right.CONDITION)
  @GetMapping("/stains")
  public List<ShopOrderResponse> stains() {
    return shopFloorService.stains();
  }

  @Needs(Right.CONDITION)
  @PostMapping("/pieces/{id}/question")
  public ShopOrderResponse ask(@PathVariable UUID id, @Valid @RequestBody TextRequest request) {
    return conditionService.ask(id, request.text());
  }

  @Needs(Right.CONDITION)
  @PostMapping("/pieces/{id}/refuse")
  public ShopOrderResponse refuse(@PathVariable UUID id, @Valid @RequestBody TextRequest request) {
    return conditionService.refuse(id, request.text());
  }

  @Needs(Right.SEE_PLACES)
  @GetMapping("/places")
  public PlacesResponse places() {
    return pieceService.places();
  }

  // ── The washer ───────────────────────────────────────────────────────────────

  @Needs(Right.WASH)
  @GetMapping("/washing")
  public List<ShopOrderResponse> washing() {
    return shopFloorService.washing();
  }

  @Needs(Right.WASH)
  @PostMapping("/parts/{id}/wash")
  public ShopOrderResponse wash(@PathVariable UUID id) {
    return shopFloorService.wash(id);
  }

  @Needs(Right.WASH)
  @PostMapping("/parts/{id}/washed")
  public ShopOrderResponse washed(@PathVariable UUID id) {
    return shopFloorService.washed(id);
  }

  /** What was washed a moment ago and can still be taken back. */
  @Needs(Right.WASH)
  @GetMapping("/washing/just-done")
  public List<JustDoneResponse> justWashed() {
    return shopFloorService.justWashed();
  }

  /** For a moment after a wrong tap. */
  @Needs(Right.WASH)
  @PostMapping("/parts/{id}/washed/undo")
  public ShopOrderResponse notWashed(@PathVariable UUID id) {
    return shopFloorService.notWashed(id);
  }

  // ── The dry cleaning ─────────────────────────────────────────────────────────

  @Needs(Right.CONDITION)
  @PostMapping("/parts/{id}/cleaned")
  public ShopOrderResponse dryCleaned(@PathVariable UUID id) {
    return shopFloorService.dryCleaned(id);
  }

  @Needs(Right.CONDITION)
  @GetMapping("/stains/just-done")
  public List<JustDoneResponse> justDryCleaned() {
    return shopFloorService.justDryCleaned();
  }

  /** For a moment after a wrong tap. */
  @Needs(Right.CONDITION)
  @PostMapping("/parts/{id}/cleaned/undo")
  public ShopOrderResponse notDryCleaned(@PathVariable UUID id) {
    return shopFloorService.notDryCleaned(id);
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

  @Needs(Right.IRON)
  @GetMapping("/my-work/just-done")
  public List<JustDoneResponse> justIroned() {
    return shopFloorService.justIroned();
  }

  /** For a moment after a wrong tap. */
  @Needs(Right.IRON)
  @PostMapping("/parts/{id}/ironed/undo")
  public ShopOrderResponse notIroned(@PathVariable UUID id) {
    return shopFloorService.notIroned(id);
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

  /** With every tap on a piece: it lies on the table. */
  @Needs(Right.PACK)
  @PostMapping("/parts/{id}/here")
  public ShopOrderResponse here(@PathVariable UUID id, @Valid @RequestBody CheckRequest request) {
    return pieceService.here(id, request);
  }

  @Needs(Right.PACK)
  @GetMapping("/checks/just-done")
  public List<JustDoneResponse> justReady() {
    return pieceService.justReady();
  }

  /** For a moment after a wrong tap on "Ready". */
  @Needs(Right.PACK)
  @PostMapping("/parts/{id}/ready/undo")
  public ShopOrderResponse notReady(@PathVariable UUID id) {
    return pieceService.notReady(id);
  }

  @Needs(Right.PACK)
  @GetMapping("/orders/{id}")
  public ShopOrderResponse order(@PathVariable UUID id) {
    return pieceService.inTheShop(id);
  }

  /** A piece that follows after the parcel is good. */
  @Needs(Right.PACK)
  @PostMapping("/pieces/{id}/accept")
  public ShopOrderResponse accept(@PathVariable UUID id) {
    return pieceService.acceptLate(id);
  }

  @Needs(Right.PACK)
  @PostMapping("/pieces/{id}/send-back")
  public ShopOrderResponse sendBack(@PathVariable UUID id, @Valid @RequestBody SendBackRequest request) {
    return pieceService.sendBack(id, request);
  }

  /** For a moment after the wrong piece was sent back. */
  @Needs(Right.PACK)
  @GetMapping("/checks/just-sent-back")
  public List<WrongTapResponse> justSentBack() {
    return pieceService.justSentBack();
  }

  @Needs(Right.PACK)
  @PostMapping("/pieces/{id}/send-back/undo")
  public ShopOrderResponse notSentBack(@PathVariable UUID id) {
    return pieceService.notSentBack(id);
  }

  /** Washers and ironers only what is on their list. */
  @Needs(Right.SHOP_WORK)
  @PostMapping("/pieces/{id}/missing")
  public ShopOrderResponse missing(@PathVariable UUID id) {
    return pieceService.missing(id);
  }

  @Needs(Right.PACK)
  @GetMapping("/missing-pieces")
  public List<SinglePieceResponse> missingPieces() {
    return pieceService.missingPieces();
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
