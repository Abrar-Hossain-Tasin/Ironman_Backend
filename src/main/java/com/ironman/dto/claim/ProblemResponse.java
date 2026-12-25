package com.ironman.dto.claim;

import com.ironman.model.UserRole;
import com.ironman.repository.ProblemRepository.Problem;
import java.time.Instant;
import java.util.UUID;

/** @param person who has to do something, or knows about it. A customer, if somebody has to call */
public record ProblemResponse(String kind, UUID orderId, String orderNumber, String customer, String phone, String piece, String person, boolean isCustomer, Instant since) {
  public static ProblemResponse from(Problem one) {
    return new ProblemResponse(one.getKind(), one.getOrderId(), one.getOrderNumber(), one.getCustomer(), one.getPhone(), one.getPiece(), one.getPerson(),
        UserRole.customer.name().equals(one.getPersonRole()), one.getSince());
  }
}
