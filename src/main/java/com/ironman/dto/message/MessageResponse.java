package com.ironman.dto.message;

import com.ironman.model.MessageKind;
import com.ironman.model.MessageState;
import com.ironman.model.MessageWay;
import com.ironman.model.OutboxMessage;
import com.ironman.model.UserRole;
import java.time.Instant;
import java.util.UUID;

/**
 * One message, for the office.
 *
 * @param onlyTest a test sender took it, so nobody got it
 * @param toDo     it did not arrive, or the customer wants a call: somebody in the office tells the person
 * @param toldBy   who did that
 */
public record MessageResponse(UUID id, Instant createdAt, String person, UserRole role, String sendTo, MessageWay way, MessageKind kind,
                              UUID orderId, String orderNumber, String title, String body, MessageState state, boolean onlyTest,
                              boolean toDo, int attempts, String lastError, Instant doneAt, String toldBy) {

  public static MessageResponse from(OutboxMessage message) {
    var order = message.getOrder();
    return new MessageResponse(message.getId(), message.getCreatedAt(), message.getUser().getFullName(), message.getUser().getRole(),
        message.getSendTo(), message.getWay(), message.getKind(), order == null ? null : order.getId(),
        order == null ? null : order.getOrderNumber(), message.getTitle(), message.getBody(), message.getState(), message.isOnlyTest(),
        message.isForTheOffice(), message.getAttempts(), message.getLastError(), message.getDoneAt(),
        message.getDoneBy() == null ? null : message.getDoneBy().getFullName());
  }
}
