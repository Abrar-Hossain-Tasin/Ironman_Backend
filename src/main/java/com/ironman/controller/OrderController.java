package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.order.AnswerRequest;
import com.ironman.dto.order.CancelRequest;
import com.ironman.dto.claim.CreateIssueRequest;
import com.ironman.dto.claim.IssueAnswerRequest;
import com.ironman.dto.claim.IssueResponse;
import com.ironman.dto.claim.WorthRequest;
import com.ironman.dto.order.StopAnswerRequest;
import com.ironman.dto.shop.TextRequest;
import com.ironman.service.StopWorkService;
import com.ironman.dto.order.OrderItemResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.order.OrderSearchResponse;
import com.ironman.dto.order.PlaceOrderRequest;
import com.ironman.dto.order.QuoteRequest;
import com.ironman.dto.order.QuoteResponse;
import com.ironman.dto.order.RescheduleRequest;
import com.ironman.dto.order.ReviewRequest;
import com.ironman.dto.order.ReviewResponse;
import com.ironman.dto.order.TrackingResponse;
import com.ironman.dto.payment.BkashRequest;
import com.ironman.dto.payment.PaymentResponse;
import com.ironman.model.OrderStatus;
import com.ironman.service.BookingService;
import com.ironman.service.ConditionService;
import com.ironman.service.IssueService;
import com.ironman.service.OrderService;
import com.ironman.service.PaymentService;
import com.ironman.service.PieceService;
import com.ironman.service.PrincipalService;
import com.ironman.service.ReviewService;
import jakarta.validation.Valid;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.io.IOException;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RequestPart;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

@RestController
@RequestMapping("/api/v1/orders")
@RequiredArgsConstructor
public class OrderController {
  private final OrderService orderService;
  private final BookingService bookingService;
  private final IssueService issueService;
  private final StopWorkService stopWorkService;
  private final ReviewService reviewService;
  private final ConditionService conditionService;
  private final PieceService pieceService;
  private final PaymentService paymentService;
  private final PrincipalService principalService;

  @Needs(Right.ASK_PRICE)
  @PostMapping("/quote")
  public QuoteResponse quote(@Valid @RequestBody QuoteRequest request) {
    return bookingService.quote(request, principalService.currentUser());
  }

  @Needs(Right.BOOK)
  @PostMapping
  public OrderResponse place(@Valid @RequestBody PlaceOrderRequest request) {
    return bookingService.book(request, principalService.currentUser());
  }

  @Needs(Right.CHANGE_ORDER)
  @PatchMapping("/{id}/reschedule")
  public OrderResponse reschedule(@PathVariable UUID id, @Valid @RequestBody RescheduleRequest request) {
    return bookingService.move(id, request);
  }

  @Needs(Right.CHANGE_ORDER)
  @PutMapping("/{id}/cancel")
  public OrderResponse cancel(@PathVariable UUID id, @Valid @RequestBody(required = false) CancelRequest request) {
    return bookingService.cancel(id, request == null ? null : request.reason());
  }

  /** Yes or no to a risky stain. */
  @Needs(Right.ANSWER_QUESTION)
  @PostMapping("/{id}/questions/{question}/answer")
  public OrderResponse answer(@PathVariable UUID id, @PathVariable UUID question, @Valid @RequestBody AnswerRequest request) {
    return conditionService.answer(id, question, request.yes());
  }

  /** The finished pieces come first, and the others follow. */
  @Needs(Right.CHANGE_ORDER)
  @PostMapping("/{id}/rest-later")
  public OrderResponse restLater(@PathVariable UUID id) {
    return pieceService.restLater(id);
  }

  @Needs(Right.SEE_ORDER)
  @GetMapping("/search")
  public OrderSearchResponse search(
      @RequestParam(required = false) String q,
      @RequestParam(required = false) List<OrderStatus> status,
      @RequestParam(required = false) LocalDate from,
      @RequestParam(required = false) LocalDate to,
      @RequestParam(required = false) BigDecimal minAmount,
      @RequestParam(required = false) BigDecimal maxAmount,
      @RequestParam(defaultValue = "0") int page,
      @RequestParam(defaultValue = "20") int size
  ) {
    return orderService.search(q, status, from, to, minAmount, maxAmount, page, size);
  }

  @Needs(Right.SEE_PARCEL)
  @GetMapping("/{id}")
  public OrderResponse detail(@PathVariable UUID id) {
    return orderService.detail(id);
  }

  @Needs(Right.SEE_ORDER)
  @GetMapping("/{id}/tracking")
  public List<TrackingResponse> tracking(@PathVariable UUID id) {
    return orderService.tracking(id);
  }

  @Needs(Right.SEE_PARCEL)
  @GetMapping("/{id}/items")
  public List<OrderItemResponse> items(@PathVariable UUID id) {
    return orderService.items(id);
  }

  @Needs(Right.SEE_ORDER)
  @GetMapping("/{id}/payments")
  public List<PaymentResponse> payments(@PathVariable UUID id) {
    return paymentService.ofOrder(id);
  }

  @Needs(Right.BOOK)
  @PostMapping("/{id}/payments/bkash")
  public OrderResponse payWithBkash(@PathVariable UUID id, @Valid @RequestBody BkashRequest request) {
    return paymentService.payWithBkash(id, request);
  }

  /** Yes or no to the cost of an order that was stopped. */
  @Needs(Right.CHANGE_ORDER)
  @PostMapping("/{id}/stop-answer")
  public OrderResponse answerStop(@PathVariable UUID id, @Valid @RequestBody StopAnswerRequest request) {
    return stopWorkService.answer(id, request.yes(), request.total());
  }

  @Needs(Right.ASK_PAY_LATER)
  @PostMapping("/{id}/pay-later-question")
  public OrderResponse askPayLater(@PathVariable UUID id, @Valid @RequestBody TextRequest request) {
    return paymentService.askPayLater(id, request.text());
  }

  @Needs(Right.REPORT)
  @PutMapping("/issues/{id}/worth")
  public IssueResponse tellWorth(@PathVariable UUID id, @Valid @RequestBody WorthRequest request) {
    return issueService.tellWorth(id, request);
  }

  @Needs(Right.REPORT)
  @PutMapping("/issues/{id}/answer")
  public IssueResponse answerIssueQuestion(@PathVariable UUID id, @Valid @RequestBody IssueAnswerRequest request) {
    return issueService.answer(id, request.text());
  }

  @Needs(Right.REPORT)
  @PostMapping("/issues/{id}/photos")
  public IssueResponse addIssuePhoto(@PathVariable UUID id, @RequestPart MultipartFile file) throws IOException {
    return issueService.addPhoto(id, file.getBytes());
  }

  @Needs(Right.REPORT)
  @PostMapping("/{id}/issues")
  public IssueResponse reportIssue(@PathVariable UUID id, @Valid @RequestBody CreateIssueRequest request) {
    return issueService.create(id, request);
  }

  @Needs(Right.SEE_ORDER)
  @GetMapping("/{id}/issues")
  public List<IssueResponse> issuesForOrder(@PathVariable UUID id) {
    return issueService.forOrder(id);
  }

  @Needs(Right.BOOK)
  @GetMapping("/issues/mine")
  public List<IssueResponse> myIssues() {
    return issueService.mine();
  }

  @Needs(Right.BOOK)
  @PostMapping("/{id}/review")
  public ReviewResponse review(@PathVariable UUID id, @Valid @RequestBody ReviewRequest request) {
    return reviewService.submit(id, request);
  }

  @Needs(Right.SEE_ORDER)
  @GetMapping("/{id}/review")
  public ResponseEntity<ReviewResponse> reviewForOrder(@PathVariable UUID id) {
    return reviewService.forOrder(id).map(ResponseEntity::ok).orElseGet(() -> ResponseEntity.noContent().build());
  }
}
