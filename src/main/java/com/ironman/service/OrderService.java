package com.ironman.service;

import com.ironman.config.NotFoundException;
import com.ironman.config.RecentCounts;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.config.TooManyRequestsException;
import com.ironman.dto.order.OrderItemResponse;
import com.ironman.dto.order.OrderNoteResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.order.OrderSearchResponse;
import com.ironman.dto.order.PublicTrackingResponse;
import com.ironman.dto.order.TrackingResponse;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderNote;
import com.ironman.model.OrderStatus;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderNoteRepository;
import com.ironman.repository.OrderTrackingRepository;
import jakarta.persistence.criteria.Predicate;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Shows orders: to everybody only what is meant for them. */
@Service
@RequiredArgsConstructor
public class OrderService {
  private static final int WRONG_DIGITS = 10;

  private final RecentCounts wrongDigits = new RecentCounts(Duration.ofMinutes(15));
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final OrderTrackingRepository trackingRepository;
  private final OrderNoteRepository noteRepository;
  private final OrderAccess orderAccess;
  private final MoneyService moneyService;

  /**
   * Customers find their own orders, the office all of them. The newest first, but before them the ones whose number ends like the digits that
   * somebody typed: "0001" is also in many phone numbers.
   *
   * @param words part of the order number, or for the office of the customer's name, phone number or e-mail
   */
  @Transactional(readOnly = true)
  public OrderSearchResponse search(String words, List<OrderStatus> statuses, LocalDate from, LocalDate to, BigDecimal minAmount,
                                    BigDecimal maxAmount, int page, int size) {
    User user = principalService.currentUser();
    Specification<LaundryOrder> wanted = (root, query, cb) -> {
      var rules = new ArrayList<Predicate>();
      if (!principalService.may(Right.SEE_ALL_ORDERS)) {
        rules.add(cb.equal(root.get("customer").get("id"), user.getId()));
      }
      if (words != null && !words.isBlank()) {
        String part = "%" + words.trim().toLowerCase(Locale.ROOT).replaceAll("([\\\\%_])", "\\\\$1") + "%";
        var customer = root.join("customer");
        // With the spaces and hyphens that people write into a phone number, and with +880 or without
        String phone = PhoneNumbers.partOf(words);
        rules.add(cb.or(
            cb.like(cb.lower(root.get("orderNumber")), part, '\\'),
            cb.like(cb.lower(customer.get("fullName")), part, '\\'),
            cb.like(customer.get("phone"), phone == null ? part : "%" + phone + "%", '\\'),
            cb.like(cb.lower(customer.get("email")), part, '\\')));
      }
      if (statuses != null && !statuses.isEmpty()) {
        rules.add(root.get("status").in(statuses));
      }
      if (from != null) {
        rules.add(cb.greaterThanOrEqualTo(root.get("createdAt"), ShopTime.startOf(from)));
      }
      if (to != null) {
        rules.add(cb.lessThan(root.get("createdAt"), ShopTime.startOf(to.plusDays(1))));
      }
      if (minAmount != null) {
        rules.add(cb.greaterThanOrEqualTo(root.get("totalAmount"), minAmount));
      }
      if (maxAmount != null) {
        rules.add(cb.lessThanOrEqualTo(root.get("totalAmount"), maxAmount));
      }
      if (words != null && words.trim().matches("[0-9]{1,4}")) {
        String end = "%-" + "0".repeat(4 - words.trim().length()) + words.trim();
        query.orderBy(cb.asc(cb.<Integer>selectCase().when(cb.like(root.get("orderNumber"), end), 0).otherwise(1)), cb.desc(root.get("createdAt")));
      } else {
        query.orderBy(cb.desc(root.get("createdAt")));
      }
      return cb.and(rules.toArray(new Predicate[0]));
    };
    var found = orderRepository.findAll(wanted,
        PageRequest.of(Math.max(0, page), Math.max(1, Math.min(100, size))));
    return new OrderSearchResponse(moneyService.shown(found.getContent()), found.getNumber(), found.getSize(), found.getTotalElements(),
        found.getTotalPages());
  }

  @Transactional(readOnly = true)
  public OrderResponse detail(UUID id) {
    return moneyService.shown(orderAccess.load(id));
  }

  @Transactional(readOnly = true)
  public List<OrderItemResponse> items(UUID id) {
    return orderAccess.load(id).getItems().stream().map(OrderItemResponse::from).toList();
  }

  /** Customers see what happened and when. Who did it in the shop is for the office. */
  @Transactional(readOnly = true)
  public List<TrackingResponse> tracking(UUID id) {
    LaundryOrder order = orderAccess.load(id);
    boolean withNames = principalService.may(Right.SEE_ALL_ORDERS);
    return trackingRepository.findByOrderIdOrderByTimestampAscSavedAtAsc(order.getId()).stream()
        .map(line -> TrackingResponse.from(line, withNames))
        .toList();
  }

  /**
   * For somebody without a sign-in who knows the order number and the last four digits of the
   * customer's phone number. Shows the status and nothing else.
   */
  @Transactional(readOnly = true)
  public List<PublicTrackingResponse> publicTracking(String orderNumber, String lastDigits) {
    // Read from a message and typed: "irm 20261227 0019" is the same number
    String number = orderNumber.trim().toUpperCase(Locale.ROOT).replaceAll("[^A-Z0-9]+", "-").replaceFirst("^([A-Z]+)-?(\\d{8})-?(\\d+)$", "$1-$2-$3");
    Duration wait = wrongDigits.waitTime(number, WRONG_DIGITS);
    if (!wait.isZero()) {
      throw new TooManyRequestsException("Too many tries for this order. Please wait a few minutes, or sign in.", wait);
    }
    String digits = PhoneNumbers.plainDigits(lastDigits);
    LaundryOrder order = orderRepository.findByOrderNumber(number)
        .filter(found -> digits.length() == 4 && found.getCustomer().getPhone().endsWith(digits))
        .orElseThrow(() -> {
          wrongDigits.add(number);
          return new NotFoundException("There is no order with this number and these four digits.");
        });
    return trackingRepository.findByOrderIdOrderByTimestampAscSavedAtAsc(order.getId()).stream()
        .filter(line -> !OrderSteps.EVENTS.contains(line.getStatus())) // which clothes somebody has is nobody else's business
        .map(PublicTrackingResponse::from)
        .toList();
  }

  // ── Notes of the office ──────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<OrderNoteResponse> notes(UUID id) {
    return noteRepository.findByOrderIdOrderByCreatedAtDesc(orderAccess.load(id).getId()).stream()
        .map(OrderNoteResponse::from).toList();
  }

  /** For the next shift: what the office wrote in the last 24 hours, on any order. */
  @Transactional(readOnly = true)
  public List<OrderNoteResponse> newNotes() {
    return noteRepository.findTop20ByCreatedAtAfterOrderByCreatedAtDesc(Instant.now().minus(Duration.ofDays(1))).stream()
        .map(OrderNoteResponse::from).toList();
  }

  @Transactional
  public OrderNoteResponse addNote(UUID id, String body) {
    var note = new OrderNote();
    note.setOrder(orderAccess.load(id));
    note.setWrittenBy(principalService.currentUser());
    note.setBody(body.trim());
    return OrderNoteResponse.from(noteRepository.save(note));
  }
}
