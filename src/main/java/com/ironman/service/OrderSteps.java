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
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.OrderTracking;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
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
      delivered, Set.of(closed, ready), // the rest of the order comes later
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
    if (now == delivered && next == ready) {
      order.setDeliveredAt(null);
    }
    switch (next) {
      case picked_up -> order.setPickedUpAt(when);
      case delivered -> order.setDeliveredAt(when);
      case closed -> order.setClosedAt(when);
      case cancelled -> order.setCancelledAt(when);
      default -> { }
    }
    write(order, next.name(), who, when, why);
  }

  /** The wrong bag was taken in. It is with the delivery man again, and the moment of the pickup stays as it was. */
  void bagIsNotIn(LaundryOrder order, User who) {
    order.setStatus(picked_up);
    write(order, picked_up.name(), who, Instant.now(), null);
  }

  /** The bag was opened: every part begins. A part without a piece has nothing to do. */
  void opened(LaundryOrder order, User who) {
    order.getParts().forEach(part -> {
      part.setStep(part.piecesHere().isEmpty() ? PartStep.ready : order.getStopAgreedAt() != null ? PartStep.final_check : PartStep.sorted);
      part.setStepSince(Instant.now());
    });
    to(order, order.slowestStep().ofOrder(), who, Instant.now(), null);
  }

  /** The bag was counted wrong. It is as if nobody had opened it. */
  void closedAgain(LaundryOrder order, User who) {
    order.getParts().forEach(part -> {
      part.setStep(PartStep.waiting);
      part.setStepSince(Instant.now());
    });
    to(order, in_shop, who, Instant.now(), null);
  }

  /** The office has changed the clothes of an open bag. A new part begins, and one that is empty now has nothing to do. */
  void sortedAgain(LaundryOrder order, User who) {
    order.getParts().stream().filter(OrderPart::isBeforeWork).forEach(part -> {
      PartStep step = part.piecesHere().isEmpty() ? PartStep.ready : PartStep.sorted;
      if (part.getStep() != step) {
        part.setStep(step);
        part.setStepSince(Instant.now());
      }
    });
    to(order, order.slowestStep().ofOrder(), who, Instant.now(), null);
  }

  /** One part goes on or back. The order follows its slowest part. */
  void part(OrderPart part, PartStep next, User who) {
    LaundryOrder order = part.getOrder();
    var now = Instant.now();
    part.setStep(next);
    part.setStepSince(now);
    part.setWashedAt(null);
    OrderStatus slowest = order.slowestStep().ofOrder();
    boolean alone = order.busyParts().size() < 2;
    if (!alone) {
      write(order, part.getKind(), next.name(), who, now, null);
    }
    if (alone || slowest == ready) {
      to(order, slowest, who, now, null);
    } else {
      order.setStatus(slowest);
    }
  }

  /** Cancelled after the pickup: everything goes to the packer as it is. */
  void onlyPacking(LaundryOrder order, User who) {
    order.getParts().stream().filter(part -> !part.piecesHere().isEmpty() && part.getStep().compareTo(PartStep.final_check) < 0).toList()
        .forEach(part -> part(part, PartStep.final_check, who));
  }

  /** Every piece is lost, so nothing can be brought back. */
  void nothingLeft(LaundryOrder order) {
    var now = Instant.now();
    order.getParts().forEach(part -> {
      part.setStep(PartStep.ready);
      part.setStepSince(now);
    });
    order.setStatus(delivered);
    order.setDeliveredAt(now);
    write(order, delivered.name(), null, now, "Nothing is left that we could bring back");
  }

  /** Nobody opened the door, or the parcel was not paid. An order that should be collected waits for a new time again. */
  void missed(Stop visit, User who, Instant when) {
    if (visit.getKind() == StopKind.pickup) {
      visit.getOrder().setStatus(booked);
    }
    write(visit.getOrder(), visit.getState().name(), who, when, null);
  }

  /** These are no steps of the order, but the customer reads later that it happened. Only for a signed-in customer: it says which clothes they are. */
  static final Set<String> EVENTS = Set.of("missing", "found", "new_time", "answer_yes", "answer_no", "no_answer", "reported");

  void event(LaundryOrder order, String what, String about, User who) {
    write(order, what, who, Instant.now(), about);
  }

  private void write(LaundryOrder order, String status, User who, Instant when, String why) {
    write(order, null, status, who, when, why);
  }

  private void write(LaundryOrder order, PartKind part, String status, User who, Instant when, String why) {
    var line = new OrderTracking();
    line.setOrder(order);
    line.setPart(part);
    line.setStatus(status);
    line.setDescription(why == null || why.isBlank() ? null : why.trim());
    line.setUpdatedBy(who);
    line.setActorRole(who == null ? null : who.getRole());
    line.setTimestamp(when);
    tracking.save(line);
  }
}
