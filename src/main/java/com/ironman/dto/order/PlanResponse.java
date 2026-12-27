package com.ironman.dto.order;

import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderStatus;
import com.ironman.model.Stop;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The visits of a day, for the office.
 *
 * @param leftOver    visits of days that are over, and nobody has finished them
 * @param deliveryMen who can go
 */
public record PlanResponse(LocalDate day, List<Row> stops, List<Row> leftOver, List<Person> deliveryMen) {

  /** @param lastHeardFrom when his app asked for something the last time. Without internet he does not know about changes */
  public record Person(UUID id, String name, Instant lastHeardFrom) {}

  /** @param sameDay the clothes shall come back on the day of the pickup */
  public record Row(StopResponse stop, UUID orderId, String orderNumber, OrderStatus orderStatus, String customer, int pieces,
                    String bagNumber, BigDecimal total, boolean sameDay) {
    public static Row from(Stop stop) {
      LaundryOrder order = stop.getOrder();
      return new Row(StopResponse.from(stop, true), order.getId(), order.getOrderNumber(), order.getStatus(),
          order.getCustomer().getFullName(), order.pieceCount(),
          order.getBagNumber(), order.getTotalAmount(), order.sameDayIsOpen());
    }
  }
}
