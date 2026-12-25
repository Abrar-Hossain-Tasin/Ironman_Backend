package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.money.BackResponse;
import com.ironman.dto.money.CreditRequest;
import com.ironman.dto.money.CreditResponse;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.money.RefundRequest;
import com.ironman.dto.money.RefundsResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.service.CreditService;
import com.ironman.service.RefundService;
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

/** Money and credits for customers, when too much was paid or something went wrong. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class RefundController {
  private final RefundService refundService;
  private final CreditService creditService;

  @Needs(Right.BOOK)
  @GetMapping("/users/me/credits")
  public List<CreditResponse> mine() {
    return creditService.mine();
  }

  @Needs(Right.SEE_ORDER)
  @GetMapping("/orders/{id}/refunds")
  public BackResponse ofOrder(@PathVariable UUID id) {
    return refundService.ofOrder(id);
  }

  @Needs(Right.REFUNDS)
  @GetMapping("/admin/refunds")
  public RefundsResponse all() {
    return refundService.all();
  }

  @Needs(Right.REFUNDS)
  @PostMapping("/admin/orders/{id}/refunds")
  public OrderResponse giveBack(@PathVariable UUID id, @Valid @RequestBody RefundRequest request) {
    return refundService.giveBack(id, request);
  }

  @Needs(Right.REFUNDS)
  @PostMapping("/admin/issues/{id}/payments")
  public RefundsResponse compensate(@PathVariable UUID id, @Valid @RequestBody RefundRequest request) {
    return refundService.compensate(id, request);
  }

  @Needs(Right.REFUNDS)
  @PutMapping("/admin/refunds/{id}/strike-out")
  public OrderResponse strikeOutRefund(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return refundService.strikeOut(id, request.reason());
  }

  @Needs(Right.CREDITS)
  @PostMapping("/admin/orders/{id}/credits")
  public CreditResponse giveCredit(@PathVariable UUID id, @Valid @RequestBody CreditRequest request) {
    return creditService.give(id, request);
  }

  @Needs(Right.CREDITS)
  @PutMapping("/admin/credits/{id}/strike-out")
  public CreditResponse strikeOutCredit(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return creditService.strikeOut(id, request.reason());
  }
}
