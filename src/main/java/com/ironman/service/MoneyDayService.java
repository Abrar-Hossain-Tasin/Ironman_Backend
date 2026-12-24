package com.ironman.service;

import com.ironman.config.ShopTime;
import com.ironman.dto.money.ExpenseResponse;
import com.ironman.dto.money.MoneyDayResponse;
import com.ironman.dto.money.RefundResponse;
import com.ironman.model.PaidWith;
import com.ironman.repository.ExpenseRepository;
import com.ironman.repository.MoneyPlaceRepository;
import com.ironman.repository.PaymentRepository;
import com.ironman.repository.RefundRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Money of one day on one screen: taken in, spent, what is left, and where every taka is now. */
@Service
@RequiredArgsConstructor
public class MoneyDayService {
  private final MoneyPlaceRepository placeRepository;
  private final PaymentRepository paymentRepository;
  private final ExpenseRepository expenseRepository;
  private final RefundRepository refundRepository;
  private final CashService cashService;
  private final CreditService creditService;

  @Transactional(readOnly = true)
  public MoneyDayResponse of(LocalDate wanted) {
    LocalDate today = ShopTime.today();
    LocalDate day = wanted == null || wanted.isAfter(today) ? today : wanted;
    var sums = placeRepository.days(day, day).stream().findFirst().orElse(null);
    var in = paymentRepository.sumsOf(day);
    BigDecimal cash = in.stream().filter(sum -> sum.getMethod() == PaidWith.cash).map(PaymentRepository.TakenIn::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal notChecked = in.stream().filter(sum -> sum.getMethod() == PaidWith.bkash && sum.getFound() == null).map(PaymentRepository.TakenIn::getTotal)
        .reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal bkash = in.stream().filter(sum -> sum.getMethod() == PaidWith.bkash).map(PaymentRepository.TakenIn::getTotal).reduce(BigDecimal.ZERO, BigDecimal::add);
    BigDecimal refunds = sums == null ? BigDecimal.ZERO : sums.getRefunds();
    BigDecimal spent = sums == null ? BigDecimal.ZERO : sums.getSpent();
    BigDecimal takenIn = sums == null ? BigDecimal.ZERO : sums.getTakenIn();
    return new MoneyDayResponse(day, sums != null && sums.getFinal(), cash, bkash, notChecked, refunds, sums == null ? BigDecimal.ZERO : sums.getWages(), spent,
        takenIn.subtract(refunds).subtract(spent),
        placeRepository.due().stream().map(due -> new MoneyDayResponse.Due(due.getState(), due.getOrders(), due.getAmount())).toList(),
        cashService.places(), cashService.envelopesOf(day), cashService.men().stream().filter(man -> man.onName().signum() != 0).toList(),
        expenseRepository.findByBusinessDayBetweenOrderByPaidAtDesc(day, day).stream().map(ExpenseResponse::from).toList(),
        refundRepository.findByBusinessDayOrderByProcessedAtDesc(day).stream().map(RefundResponse::from).toList(),
        creditService.given().stream().filter(credit -> ShopTime.dayOf(credit.givenAt()).equals(day)).toList(),
        placeRepository.openDays(today.minusDays(1)));
  }
}
