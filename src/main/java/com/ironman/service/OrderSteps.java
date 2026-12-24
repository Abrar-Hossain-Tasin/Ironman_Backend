package com.ironman.service;

import static com.ironman.model.OrderStatus.booked;
import static com.ironman.model.OrderStatus.cancelled;
import static com.ironman.model.OrderStatus.closed;
import static com.ironman.model.OrderStatus.delivered;
import static com.ironman.model.OrderStatus.delivery_planned;
import static com.ironman.model.OrderStatus.in_shop;
import static com.ironman.model.OrderStatus.on_the_way_to_pickup;
import static com.ironman.model.OrderStatus.out_for_delivery;
import static com.ironman.model.OrderStatus.picked_up;
import static com.ironman.model.OrderStatus.pickup_planned;
import static com.ironman.model.OrderStatus.ready;

import com.ironman.config.BadRequestException;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderStatus;
import com.ironman.model.OrderTracking;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.OrderTrackingRepository;
import java.time.Instant;
import java.util.EnumMap;
import java.util.Map;
import java.util.Set;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/** The only place that changes the status of an order. Every change is one line in its history. */
@Component
@RequiredArgsConstructor
public class OrderSteps {
  /** Where an order can go from here. Between the steps in the shop it goes both ways. */
  private static final Map<OrderStatus, Set<OrderStatus>> NEXT = new EnumMap<>(Map.of(
      booked, Set.of(pickup_planned, cancelled),
      pickup_planned, Set.of(booked, on_the_way_to_pickup, picked_up, cancelled),
      on_the_way_to_pickup, Set.of(booked, pickup_planned, picked_up, cancelled),
      picked_up, Set.of(in_shop),
      ready, Set.of(delivery_planned, out_for_delivery),
      delivery_planned, Set.of(ready, out_for_delivery),
      out_for_delivery, Set.of(ready, delivery_planned, delivered),
      delivered, Set.of(closed),
      closed, Set.of(),
      cancelled, Set.of()));

  private final OrderTrackingRepository tracking;

  static boolean allowed(OrderStatus from, OrderStatus to) {
    return NEXT.getOrDefault(from, Set.of()).contains(to)
        || OrderStatus.IN_THE_SHOP.contains(from) && OrderStatus.IN_THE_SHOP.contains(to);
  }

  /** The first line of every order. */
  void booked(LaundryOrder order, User who) {
    write(order, booked.name(), who, order.getCreatedAt(), null);
  }

  /** @param when the moment it happened, which can be earlier than now */
  void to(LaundryOrder order, OrderStatus next, User who, Instant when, String why) {
    OrderStatus now = order.getStatus();
    if (now == next) {
      return;
    }
    if (!allowed(now, next)) {
      throw new BadRequestException("This is not possible any more. The order is already at another step.");
    }
    order.setStatus(next);
    switch (next) {
      case picked_up -> order.setPickedUpAt(when);
      case delivered -> order.setDeliveredAt(when);
      case closed -> order.setClosedAt(when);
      case cancelled -> order.setCancelledAt(when);
      default -> { }
    }
    write(order, next.name(), who, when, why);
  }

  /** Nobody opened the door. An order that should be collected waits for a new time again. */
  void nobodyHome(Stop visit, User who, Instant when) {
    if (visit.getKind() == StopKind.pickup) {
      visit.getOrder().setStatus(booked);
    }
    write(visit.getOrder(), visit.getState().name(), who, when, null);
  }

  private void write(LaundryOrder order, String status, User who, Instant when, String why) {
    var line = new OrderTracking();
    line.setOrder(order);
    line.setStatus(status);
    line.setDescription(why == null || why.isBlank() ? null : why.trim());
    line.setUpdatedBy(who);
    line.setActorRole(who == null ? null : who.getRole());
    line.setTimestamp(when);
    tracking.save(line);
  }
}
