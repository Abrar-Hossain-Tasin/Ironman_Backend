package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.shop.FinishedRequest;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.model.DoneWhenStopped;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.model.StainAnswer;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Cancelled after the pickup. The work stops, the shop counts what is finished, and the customer sees the cost and says yes. */
@Service
@RequiredArgsConstructor
public class StopWorkService {
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final OrderAccess orderAccess;
  private final OrderSteps orderSteps;
  private final StopCost stopCost;
  private final CouponService couponService;
  private final PieceBill pieceBill;
  private final SameDay sameDay;
  private final MoneyService moneyService;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  /** By the office, after the customer has called. As long as the bag is closed there is nothing to count. */
  @Transactional
  public OrderResponse stop(UUID id, String reason) {
    LaundryOrder order = orderAccess.loadForUpdate(id);
    if (order.canCancel()) {
      throw new BadRequestException("Nothing was collected yet. Please cancel the order.");
    }
    if (order.getStoppedAt() != null) {
      throw new BadRequestException("The work on this order is stopped already.");
    }
    if (order.getStatus() == OrderStatus.cancelled || order.getStatus().compareTo(OrderStatus.final_check) > 0) {
      throw new BadRequestException("Everything is finished already, so there is nothing to stop.");
    }
    User me = principalService.currentUser();
    order.setStoppedAt(Instant.now());
    order.setStoppedBy(me);
    order.setStopReason(reason.trim());
    historyService.orderChanged(id, "order", id, "stopped", null, "asked", reason.trim());
    if (order.getStatus().compareTo(OrderStatus.sorted) < 0) {
      nothingIsDone(order);
      isCounted(order, me);
    } else {
      notificationService.notifyShop(MessageKind.stopped, order, null, "Stop: " + order.getOrderNumber(),
          "The customer cancels. Please do nothing more, and count what is finished.");
      order.getParts().stream().map(OrderPart::getIroner).filter(Objects::nonNull).distinct().forEach(ironer ->
          notificationService.notifyUser(ironer, MessageKind.stopped, order, null, "Stop: " + order.getOrderNumber(), "The customer cancels. Please do not iron any more of it. What is ironed is paid."));
    }
    return moneyService.shown(order);
  }

  /** How far every line is. It can be counted again until the customer has said yes. */
  @Transactional
  public ShopOrderResponse count(UUID id, FinishedRequest request) {
    LaundryOrder order = orderRepository.findForUpdate(id).orElseThrow(() -> new NotFoundException("Order not found"));
    if (!order.waitsForTheYes() || order.getStatus().compareTo(OrderStatus.sorted) < 0) {
      throw new BadRequestException("There is nothing to count for this order.");
    }
    Map<UUID, FinishedRequest.Line> given = new HashMap<>();
    request.lines().forEach(line -> given.put(line.itemId(), line));
    List<OrderItem> lines = order.getItems().stream().filter(item -> !pieces(order, item).isEmpty()).toList();
    if (given.size() != request.lines().size() || !given.keySet().equals(new HashSet<>(lines.stream().map(OrderItem::getId).toList()))) {
      throw new BadRequestException("Please load the page again and count every line.");
    }
    nothingIsDone(order);
    lines.forEach(item -> count(order, item, given.get(item.getId())));
    isCounted(order, principalService.currentUser());
    return ShopOrderResponse.from(order);
  }

  /** Pieces that never came to us, or that the office has taken off the count, are not part of it. */
  private static void nothingIsDone(LaundryOrder order) {
    order.getPieces().stream().filter(piece -> !PieceMark.NEVER_HERE.contains(piece.getMark())).forEach(piece -> piece.setDoneWhenStopped(DoneWhenStopped.nothing));
  }

  private void count(LaundryOrder order, OrderItem item, FinishedRequest.Line line) {
    List<Piece> pieces = pieces(order, item);
    String name = PieceService.nameOf(item);
    long packed = pieces.stream().filter(piece -> piece.getAcceptedAt() != null).count();
    if (line.finished() + line.washed() > pieces.size()) {
      throw new BadRequestException(name + ": only " + pieces.size() + " are here.");
    }
    if (line.finished() < packed) {
      throw new BadRequestException(name + ": " + packed + " are packed already, so they are finished.");
    }
    if (line.washed() > 0 && stopCost.priceOfWashing(item).isEmpty()) {
      throw new BadRequestException(name + ": there is no price for cleaning alone. Please finish this piece, or count it as not done.");
    }
    for (int i = 0; i < line.finished() + line.washed(); i++) {
      pieces.get(i).setDoneWhenStopped(i < line.finished() ? DoneWhenStopped.finished : DoneWhenStopped.washed);
    }
  }

  /** Those that can be finished: first the packed ones, and last the ones that lie aside. */
  private static List<Piece> pieces(LaundryOrder order, OrderItem item) {
    return order.getPieces().stream().filter(piece -> piece.isOf(item) && piece.isHere() && piece.getMark() != PieceMark.refused && !piece.isTooMuch())
        .sorted(Comparator.comparing((Piece piece) -> piece.getAcceptedAt() == null).thenComparing(Piece::isAside)
            .thenComparing(Piece::getTagNumber, Comparator.nullsLast(Comparator.naturalOrder()))).toList();
  }

  private void isCounted(LaundryOrder order, User who) {
    order.setStopCountedAt(Instant.now());
    order.setStopCountedBy(who);
    BigDecimal total = stopCost.of(order).total();
    long finished = order.getPieces().stream().filter(piece -> piece.getDoneWhenStopped() == DoneWhenStopped.finished).count();
    String text = finished + " of " + order.pieceCount() + " pieces are finished. If the clothes come back now, it costs " + MoneyService.text(total) + ".";
    notificationService.notifyUser(order.getCustomer(), MessageKind.stopped, order, null, "Your order is stopped: " + order.getOrderNumber(),
        text + " Please say yes on the page of the order, or call us.");
    notificationService.notifyAdmins(MessageKind.stopped, order, null, "Stopped: " + order.getOrderNumber(), text + " Now the customer has to say yes.");
  }

  /**
   * By the customer, or by the office for somebody who calls. After a no the work goes on as before.
   *
   * @param total what the person has seen
   */
  @Transactional
  public OrderResponse answer(UUID id, boolean yes, BigDecimal total) {
    LaundryOrder order = orderAccess.loadForUpdate(id);
    if (!order.waitsForTheYes()) {
      throw new BadRequestException("Nothing waits for an answer any more.");
    }
    User me = principalService.currentUser();
    String by = me.getId().equals(order.getCustomer().getId()) ? "By the customer" : "By the customer, in a call";
    if (yes) {
      isAgreed(order, total, by, me);
    } else {
      historyService.orderChanged(id, "order", id, "stopped", "asked", "goes on", by);
      order.getPieces().forEach(piece -> piece.setDoneWhenStopped(null));
      order.goesOnAgain();
      notificationService.notifyShop(MessageKind.stopped, order, null, "It goes on: " + order.getOrderNumber(), "The customer does not cancel. Please finish it.");
      notificationService.notifyAdmins(MessageKind.stopped, order, null, "It goes on: " + order.getOrderNumber(), "The customer does not cancel.");
      notificationService.notifyUser(order.getCustomer(), MessageKind.own_change, order, null, "We go on: " + order.getOrderNumber(), "Your order is not cancelled. We finish it.");
    }
    return moneyService.shown(order);
  }

  private void isAgreed(LaundryOrder order, BigDecimal total, String by, User me) {
    if (order.getStopCountedAt() == null) {
      throw new BadRequestException("The shop has not counted yet what is finished. Please wait a moment.");
    }
    PriceRule.Bill bill = stopCost.of(order);
    if (total == null || bill.total().compareTo(total) != 0) {
      throw new BadRequestException("It costs " + MoneyService.text(bill.total()) + ". Please check it and answer again.");
    }
    order.getPieces().stream().filter(piece -> !PieceMark.NEVER_HERE.contains(piece.getMark()) && piece.getMark() != PieceMark.lost).forEach(piece -> settle(order, piece));
    historyService.orderChanged(order.getId(), "order", order.getId(), "stopped", "asked", MoneyService.text(bill.total()), by);
    order.setStopAgreedAt(Instant.now());
    sameDay.cancelledAfterThePickup(order);
    pieceBill.write(order, bill, "The order was cancelled after the pickup");
    if (order.getStatus().compareTo(OrderStatus.sorted) >= 0) {
      orderSteps.onlyPacking(order, me);
    }
    notificationService.notifyShop(MessageKind.stopped, order, null, "Cancelled: " + order.getOrderNumber(), "The customer has said yes. Please pack everything as it is.");
    notificationService.notifyAdmins(MessageKind.stopped, order, null, "Cancelled: " + order.getOrderNumber(), "The customer has said yes to " + MoneyService.text(bill.total()) + ". The clothes go back.");
    notificationService.notifyUser(order.getCustomer(), MessageKind.own_change, order, null, "Cancelled: " + order.getOrderNumber(),
        "It costs " + MoneyService.text(bill.total()) + ". We bring your clothes back on " + StopService.visitText(order.visit(StopKind.delivery)) + ".");
  }

  private void settle(LaundryOrder order, Piece piece) {
    if (piece.getMark() == PieceMark.missing) {
      piece.setPrice(BigDecimal.ZERO);
      piece.setPriceReason("Missing when the order was cancelled");
      return;
    }
    DoneWhenStopped done = piece.getDoneWhenStopped() == null ? DoneWhenStopped.nothing : piece.getDoneWhenStopped();
    piece.setLaterAgreedAt(null);
    if (piece.getMark() == PieceMark.refused) {
      return; // it goes back untouched anyway
    }
    if (done == DoneWhenStopped.nothing) {
      piece.openQuestion().ifPresent(question -> question.answered(StainAnswer.no_answer, null));
      piece.setMark(PieceMark.refused);
      piece.setPrice(BigDecimal.ZERO);
      piece.setPriceReason("Cancelled before it was done");
      return;
    }
    piece.setMark(null);
    if (done == DoneWhenStopped.washed) {
      piece.setPrice(stopCost.priceOfWashing(piece.getItem()).orElseThrow());
      piece.setPriceReason("Cancelled when it was washed and not ironed");
    }
  }
}
