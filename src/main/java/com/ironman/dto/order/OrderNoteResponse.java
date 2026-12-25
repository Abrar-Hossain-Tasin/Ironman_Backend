package com.ironman.dto.order;

import com.ironman.model.OrderNote;
import java.time.Instant;
import java.util.UUID;

public record OrderNoteResponse(String body, String writtenBy, Instant createdAt, UUID orderId, String orderNumber) {
  public static OrderNoteResponse from(OrderNote note) {
    return new OrderNoteResponse(note.getBody(), note.getWrittenBy().getFullName(), note.getCreatedAt(),
        note.getOrder().getId(), note.getOrder().getOrderNumber());
  }
}
