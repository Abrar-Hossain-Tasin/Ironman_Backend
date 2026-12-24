package com.ironman.dto.money;

import com.ironman.model.MoneyPlace;
import com.ironman.model.MoneyTransfer;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;

public record TransferResponse(UUID id, MoneyPlace from, MoneyPlace to, String person, BigDecimal amount, String reason, String madeBy, Instant at) {
  public static TransferResponse from(MoneyTransfer one) {
    return new TransferResponse(one.getId(), one.getFromPlace(), one.getToPlace(), one.getPerson() == null ? null : one.getPerson().getFullName(), one.getAmount(),
        one.getReason(), one.getMadeBy().getFullName(), one.getMadeAt());
  }
}
