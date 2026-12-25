package com.ironman.dto.history;

import com.ironman.repository.ChangesRepository.Change;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

/** One page of who changed what. */
public record HistoryResponse(List<Entry> entries, int page, int size, long total) {
  /**
   * @param by    "The system" if nobody signed in did it
   * @param about the name of what was changed, if it is not an order
   */
  public record Entry(Instant at, String by, String subject, String about, String what, UUID orderId, String orderNumber,
      String oldValue, String newValue, String reason) {
    public static Entry from(Change change) {
      return new Entry(change.getAt(), change.getPerson() == null ? "The system" : change.getPerson(), change.getSubject(), change.getAbout(), change.getWhat(),
          change.getOrderId(), change.getOrderNumber(), change.getOldValue(), change.getNewValue(), change.getReason());
    }
  }
}
