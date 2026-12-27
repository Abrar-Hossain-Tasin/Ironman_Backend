package com.ironman.controller;

import com.ironman.service.CountService;
import com.ironman.dto.order.CountChangeResponse;
import com.ironman.dto.order.CountChangeRequest;
import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.order.ExtraPiecesRequest;
import com.ironman.dto.order.ExtraPiecesResponse;
import com.ironman.dto.order.NeverCameRequest;
import com.ironman.dto.order.OrderNoteRequest;
import com.ironman.dto.order.OrderNoteResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.payment.PayLaterRequest;
import com.ironman.service.OrderService;
import com.ironman.service.PaymentService;
import com.ironman.service.PieceService;
import com.ironman.service.StopWorkService;
import com.ironman.dto.shop.TextRequest;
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

@RestController
@RequestMapping("/api/v1/admin/orders")
@RequiredArgsConstructor
public class AdminOrderController {
  private final OrderService orderService;
  private final PieceService pieceService;
  private final PaymentService paymentService;
  private final StopWorkService stopWorkService;
  private final CountService countService;

  @Needs(Right.SEE_ALL_ORDERS)
  @GetMapping("/notes")
  public List<OrderNoteResponse> newNotes() {
    return orderService.newNotes();
  }

  @Needs(Right.SEE_ALL_ORDERS)
  @GetMapping("/{id}/notes")
  public List<OrderNoteResponse> notes(@PathVariable UUID id) {
    return orderService.notes(id);
  }

  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/notes")
  public OrderNoteResponse addNote(@PathVariable UUID id, @Valid @RequestBody OrderNoteRequest request) {
    return orderService.addNote(id, request.body());
  }

  /** Pieces that nobody counted at the door, and the new total with them. */
  @Needs(Right.PLAN_WORK)
  @GetMapping("/{id}/extra-pieces")
  public ExtraPiecesResponse extraPieces(@PathVariable UUID id) {
    return pieceService.extras(id);
  }

  /** What the customer said about them. */
  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/extra-pieces")
  public OrderResponse answerExtraPieces(@PathVariable UUID id, @Valid @RequestBody ExtraPiecesRequest request) {
    return pieceService.answerExtras(id, request);
  }

  /** Pieces that the shop did not find in the bag, and the total without them. */
  @Needs(Right.PLAN_WORK)
  @GetMapping("/{id}/never-came")
  public ExtraPiecesResponse notInTheBag(@PathVariable UUID id) {
    return pieceService.notInTheBag(id);
  }

  /** The customer agrees that the count at the door was wrong. */
  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/never-came")
  public OrderResponse neverCame(@PathVariable UUID id, @Valid @RequestBody NeverCameRequest request) {
    return pieceService.neverCame(id, request);
  }

  /** What can still be changed about the count. */
  @Needs(Right.PLAN_WORK)
  @GetMapping("/{id}/count")
  public CountChangeResponse count(@PathVariable UUID id) {
    return countService.now(id);
  }

  /** The new total, before the customer says yes. Nothing is changed. */
  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/count/total")
  public CountChangeResponse.Total countTotal(@PathVariable UUID id, @Valid @RequestBody CountChangeRequest request) {
    return countService.total(id, request);
  }

  /** The count was wrong, and the customer has said yes to another one in a call. */
  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/count")
  public OrderResponse changeCount(@PathVariable UUID id, @Valid @RequestBody CountChangeRequest request) {
    return countService.change(id, request);
  }

  /** The customer wants to cancel, and the clothes are with us already. */
  @Needs(Right.PLAN_WORK)
  @PostMapping("/{id}/stop")
  public OrderResponse stop(@PathVariable UUID id, @Valid @RequestBody TextRequest request) {
    return stopWorkService.stop(id, request.text());
  }

  @Needs(Right.PAY_LATER)
  @PutMapping("/{id}/pay-later")
  public OrderResponse payLater(@PathVariable UUID id, @Valid @RequestBody PayLaterRequest request) {
    return paymentService.allowPayLater(id, request);
  }
}
