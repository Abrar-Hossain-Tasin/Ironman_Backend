package com.ironman.dto.claim;

import com.ironman.model.LaundryOrder;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.UserRole;
import com.ironman.repository.ProblemRepository.Problem;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.UUID;

/**
 * @param person who has to do something, or knows about it. A customer, if somebody has to call
 * @param visit  what comes next for an order that is late
 * @param amount of an envelope: so much too much, or below 0 too little
 */
public record ProblemResponse(String kind, UUID orderId, String orderNumber, String customer, String phone, String piece, String person, boolean isCustomer, Instant since,
                              BigDecimal amount, Visit visit) {
  public record Visit(StopKind kind, LocalDate day, LocalTime startsAt, LocalTime endsAt) {}

  public static ProblemResponse from(Problem one, LaundryOrder late) {
    Stop next = late == null ? null : late.visit(late.getPickedUpAt() == null ? StopKind.pickup : StopKind.delivery);
    return new ProblemResponse(one.getKind(), one.getOrderId(), one.getOrderNumber(), one.getCustomer(), one.getPhone(), one.getPiece(), one.getPerson(),
        UserRole.customer.name().equals(one.getPersonRole()), one.getSince(), one.getAmount(),
        next == null ? null : new Visit(next.getKind(), next.getDay(), next.getWindow().getStartsAt(), next.getWindow().getEndsAt()));
  }
}
