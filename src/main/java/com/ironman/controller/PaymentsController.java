package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.payment.FoundRequest;
import com.ironman.dto.payment.OfficePaymentRequest;
import com.ironman.dto.payment.PaymentResponse;
import com.ironman.dto.payment.PaymentsResponse;
import com.ironman.dto.payment.StrikePaymentRequest;
import com.ironman.service.PaymentService;
import jakarta.validation.Valid;
import java.time.LocalDate;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/** The money that came in, and the check of the bKash numbers. */
@RestController
@RequestMapping("/api/v1/payments")
@RequiredArgsConstructor
@Needs(Right.CHECK_PAYMENTS)
public class PaymentsController {
  private final PaymentService paymentService;

  /** @param from and to: without them, today */
  @GetMapping
  public PaymentsResponse payments(@RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate from,
                                   @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE) LocalDate to) {
    return paymentService.between(from, to);
  }

  @PutMapping("/{id}/verify")
  public PaymentResponse found(@PathVariable UUID id, @Valid @RequestBody(required = false) FoundRequest request) {
    return paymentService.found(id, request == null ? null : request.amount());
  }

  @PutMapping("/{id}/not-found")
  public PaymentResponse notFound(@PathVariable UUID id) {
    return paymentService.notFound(id);
  }

  /** Written down wrong. With an amount the right one takes its place. */
  @PutMapping("/{id}/strike-out")
  public PaymentResponse strikeOut(@PathVariable UUID id, @Valid @RequestBody StrikePaymentRequest request) {
    return paymentService.strikeOut(id, request.reason(), request.amount());
  }

  @PostMapping("/orders/{orderId}")
  public OrderResponse writeDown(@PathVariable UUID orderId, @Valid @RequestBody OfficePaymentRequest request) {
    return paymentService.writeDown(orderId, request);
  }
}
