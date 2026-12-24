package com.ironman.dto.order;

import com.ironman.model.OrderNote;
import java.time.Instant;

public record OrderNoteResponse(String body, String writtenBy, Instant createdAt) {
  public static OrderNoteResponse from(OrderNote note) {
    return new OrderNoteResponse(note.getBody(), note.getWrittenBy().getFullName(), note.getCreatedAt());
  }
}
