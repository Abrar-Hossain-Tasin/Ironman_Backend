package com.ironman.dto.money;

import com.ironman.model.Expense;
import com.ironman.model.MoneyPlace;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.UUID;

/** @param struck why it does not count any more */
public record ExpenseResponse(UUID id, String kind, String kindName, String kindNameBn, String description, BigDecimal amount, MoneyPlace paidFrom, String takenBy, LocalDate from, LocalDate until,
                              String paidBy, Instant at, LocalDate day, String struck, String struckBy) {
  public static ExpenseResponse from(Expense one) {
    return new ExpenseResponse(one.getId(), one.getKind(), one.getKindName(), one.getKindNameBn(), one.getDescription(), one.getAmount(), one.getPaidFrom(), one.getTakenByName(), one.getPeriodFrom(),
        one.getPeriodTo(), one.getPaidBy().getFullName(), one.getPaidAt(), one.getBusinessDay(), one.getStruckReason(),
        one.getStruckBy() == null ? null : one.getStruckBy().getFullName());
  }
}
