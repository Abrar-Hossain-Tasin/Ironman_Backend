package com.ironman.controller;

import com.ironman.config.Needs;
import com.ironman.config.Right;
import com.ironman.dto.money.AmountRequest;
import com.ironman.dto.money.CashOfficeResponse;
import com.ironman.dto.money.ChangeRequest;
import com.ironman.dto.money.CloseDayRequest;
import com.ironman.dto.money.EnvelopeRequest;
import com.ironman.dto.money.MoneyDayResponse;
import com.ironman.dto.money.MyCashResponse;
import com.ironman.dto.common.ReasonRequest;
import com.ironman.dto.money.RecountRequest;
import com.ironman.dto.money.TransferRequest;
import com.ironman.dto.payment.PaymentResponse;
import com.ironman.service.CashService;
import com.ironman.service.MoneyDayService;
import jakarta.validation.Valid;
import java.time.LocalDate;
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
import org.springframework.web.bind.annotation.RestController;

/** Cash from the door to the closed day. */
@RestController
@RequestMapping("/api/v1")
@RequiredArgsConstructor
public class CashController {
  private final CashService cashService;
  private final MoneyDayService moneyDayService;

  @Needs(Right.DELIVER)
  @GetMapping("/delivery/cash")
  public MyCashResponse mine() {
    return cashService.mine();
  }

  @Needs(Right.DELIVER)
  @PostMapping("/delivery/cash/envelopes")
  public MyCashResponse close(@Valid @RequestBody EnvelopeRequest request) {
    return cashService.close(request);
  }

  @Needs(Right.DELIVER)
  @PutMapping("/delivery/cash/envelopes/{id}/answer")
  public MyCashResponse answer(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return cashService.answer(id, request.reason());
  }

  @Needs(Right.CASH)
  @GetMapping("/admin/cash")
  public CashOfficeResponse office() {
    return cashService.office();
  }

  @Needs(Right.CASH)
  @GetMapping("/admin/cash/envelopes/{id}/payments")
  public List<PaymentResponse> paymentsOf(@PathVariable UUID id) {
    return cashService.paymentsOf(id);
  }

  @Needs(Right.CASH)
  @PutMapping("/admin/cash/envelopes/{id}/count")
  public CashOfficeResponse count(@PathVariable UUID id, @Valid @RequestBody AmountRequest request) {
    return cashService.count(id, request.amount());
  }

  @Needs(Right.CASH)
  @PutMapping("/admin/cash/envelopes/{id}/recount")
  public CashOfficeResponse recount(@PathVariable UUID id, @Valid @RequestBody RecountRequest request) {
    return cashService.recount(id, request.amount(), request.reason().trim());
  }

  @Needs(Right.CASH)
  @PutMapping("/admin/cash/envelopes/{id}/explain")
  public CashOfficeResponse explain(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return cashService.explain(id, request.reason());
  }

  @Needs(Right.CASH)
  @PostMapping("/admin/cash/change")
  public CashOfficeResponse giveChange(@Valid @RequestBody ChangeRequest request) {
    return cashService.giveChange(request.personId(), request.amount());
  }

  @Needs(Right.CASH)
  @PostMapping("/admin/cash/transfers")
  public CashOfficeResponse move(@Valid @RequestBody TransferRequest request) {
    return cashService.move(request);
  }

  @Needs(Right.CASH)
  @PutMapping("/admin/cash/days/{day}/close")
  public CashOfficeResponse closeDay(@PathVariable LocalDate day, @Valid @RequestBody CloseDayRequest request) {
    return cashService.closeDay(day, request.note());
  }

  @Needs(Right.FORGIVE_SHORTAGE)
  @PostMapping("/admin/cash/men/{id}/take-off")
  public CashOfficeResponse takeOffTheName(@PathVariable UUID id, @Valid @RequestBody ReasonRequest request) {
    return cashService.takeOffTheName(id, request.reason());
  }

  /** @param day empty: today */
  @Needs(Right.SEE_MONEY)
  @GetMapping("/admin/money")
  public MoneyDayResponse money(@RequestParam(required = false) LocalDate day) {
    return moneyDayService.of(day);
  }
}
