package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.delivery.CountRequest;
import com.ironman.dto.order.CountChangeRequest;
import com.ironman.dto.order.CountChangeResponse;
import com.ironman.dto.order.OrderItemRequest;
import com.ironman.dto.order.OrderResponse;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartStep;
import com.ironman.model.Piece;
import com.ironman.model.PieceCount;
import com.ironman.model.PieceMark;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PieceRepository;
import java.math.BigDecimal;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The count was wrong, and the customer says yes to another one in a call. Possible from the pickup until the work begins. */
@Service
@RequiredArgsConstructor
public class CountService {
  private final LaundryOrderRepository orderRepository;
  private final PieceRepository pieceRepository;
  private final OrderAccess orderAccess;
  private final PieceService pieceService;
  private final BookingService bookingService;
  private final CouponService couponService;
  private final MoneyService moneyService;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  @Transactional(readOnly = true)
  public CountChangeResponse now(UUID id) {
    LaundryOrder order = orderAccess.load(id);
    String whyNot = whyNot(order);
    return new CountChangeResponse(whyNot, whyNot == null && isClosedBag(order), order.getItems().stream().map(item -> {
      int now = counted(order, item).size();
      boolean open = whyNot == null && isBeforeWork(item);
      return new CountChangeResponse.Line(item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(), item.getNotes(), now,
          open ? now - canGo(order, item).size() : now, open, item.getUnitPrice());
    }).toList());
  }

  @Transactional(readOnly = true)
  public CountChangeResponse.Total total(UUID id, CountChangeRequest request) {
    LaundryOrder order = orderAccess.load(id);
    Map<OrderItem, Integer> wanted = wanted(order, request);
    int pieces = wanted.values().stream().mapToInt(Integer::intValue).sum() + more(request).stream().mapToInt(OrderItemRequest::quantity).sum();
    return new CountChangeResponse.Total(pieces, bill(order, wanted, request).total());
  }

  @Transactional
  public OrderResponse change(UUID id, CountChangeRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(id);
    Map<OrderItem, Integer> wanted = wanted(order, request);
    if (request.agreedName() == null || request.agreedName().isBlank()) {
      throw new BadRequestException("Please write who said yes on the phone.");
    }
    PriceRule.Bill bill = bill(order, wanted, request);
    if (request.total() == null || bill.total().compareTo(request.total()) != 0) {
      throw new BadRequestException("The total is " + MoneyService.text(bill.total()) + ". Please tell the customer again.");
    }
    String who = request.agreedName().trim();
    int before = wanted.keySet().stream().mapToInt(item -> counted(order, item).size()).sum();
    wanted.forEach((item, quantity) -> {
      int difference = quantity - counted(order, item).size();
      canGo(order, item).stream().limit(Math.max(0, -difference)).forEach(piece -> {
        piece.neverCame();
      });
      add(order, item, difference);
      // One entry for the line, however many pieces it is about
      if (difference != 0) {
        historyService.orderChanged(id, "order", id, "number_of_clothes", quantity - difference + " × " + PieceService.nameOf(item), quantity + " × " + PieceService.nameOf(item), who + " agreed in a call");
      }
    });
    for (OrderItemRequest line : more(request)) {
      OrderItem item = bookingService.addLineAtTheDoor(order, line);
      orderRepository.flush(); // it gets its id
      add(order, item, line.quantity());
    }
    couponService.recount(order, bill.services());
    bill.writeInto(order);
    PieceCount count = pieceService.officeCount(order, who, bill.total(), request.reason() == null || request.reason().isBlank()
        ? "The count was " + before + ", and the customer said another number" : request.reason().trim());
    notificationService.notifyUser(order.getCustomer(), MessageKind.count, order, count.getId(), "New count for " + order.getOrderNumber(),
        PieceService.total(count) + (PieceService.total(count) == 1 ? " piece, " : " pieces, ") + MoneyService.text(bill.total()) + ". Agreed by " + who + " in a call.");
    return moneyService.shown(order);
  }

  /** Both sides agreed on them, so they cost their price at once. */
  private void add(LaundryOrder order, OrderItem item, int howMany) {
    for (int i = 0; i < howMany; i++) {
      Piece piece = Piece.foundInTheBag(item);
      piece.setMark(null);
      piece.setPrice(item.getUnitPrice());
      piece.setPriceReason(null);
      if (!isClosedBag(order)) {
        piece.setTagNumber(pieceRepository.nextTag());
      }
      order.getPieces().add(pieceRepository.save(piece));
    }
  }

  private Map<OrderItem, Integer> wanted(LaundryOrder order, CountChangeRequest request) {
    String whyNot = whyNot(order);
    if (whyNot != null) {
      throw new BadRequestException(whyNot);
    }
    Map<UUID, Integer> given = new HashMap<>();
    request.lines().forEach(line -> given.put(line.itemId(), line.quantity()));
    if (given.size() != request.lines().size() || !given.keySet().equals(order.getItems().stream().map(OrderItem::getId).collect(Collectors.toSet()))) {
      throw new BadRequestException("Please load the page again and count every line.");
    }
    Map<OrderItem, Integer> wanted = order.getItems().stream().collect(Collectors.toMap(item -> item, item -> given.get(item.getId())));
    wanted.forEach((item, quantity) -> {
      int now = counted(order, item).size();
      if (quantity != now && !isBeforeWork(item) || quantity < now - canGo(order, item).size()) {
        throw new BadRequestException(PieceService.nameOf(item) + ": the work has begun, so this number cannot be changed any more.");
      }
    });
    if (!more(request).isEmpty() && !isClosedBag(order)) {
      throw new BadRequestException("The bag is open already, so nothing else can be in it.");
    }
    if (more(request).isEmpty() && wanted.entrySet().stream().allMatch(one -> one.getValue() == counted(order, one.getKey()).size())) {
      throw new BadRequestException("This is the count as it is.");
    }
    if (more(request).isEmpty() && wanted.values().stream().allMatch(quantity -> quantity == 0)) {
      throw new BadRequestException("Nothing would be left. Please stop the order instead.");
    }
    return wanted;
  }

  private PriceRule.Bill bill(LaundryOrder order, Map<OrderItem, Integer> wanted, CountChangeRequest request) {
    BigDecimal services = order.getServicesTotal();
    for (var one : wanted.entrySet()) {
      OrderItem item = one.getKey();
      int difference = one.getValue() - counted(order, item).size();
      services = difference > 0 ? services.add(item.getUnitPrice().multiply(BigDecimal.valueOf(difference)))
          : canGo(order, item).stream().limit(-difference).map(Piece::getPrice).reduce(services, BigDecimal::subtract);
    }
    for (OrderItemRequest line : more(request)) {
      services = services.add(bookingService.priceOf(line).getPrice().multiply(BigDecimal.valueOf(line.quantity())));
    }
    return PriceRule.bill(order, services, couponService.discountFor(order, services));
  }

  private static List<OrderItemRequest> more(CountChangeRequest request) {
    return request.more() == null ? List.of() : request.more();
  }

  private static String whyNot(LaundryOrder order) {
    if (order.getStoppedAt() != null) {
      return "The work on this order was stopped, so its count stays.";
    }
    if (order.getStatus().compareTo(OrderStatus.picked_up) < 0) {
      return "Nothing was counted yet. The delivery man counts at the door.";
    }
    if (!isClosedBag(order) && order.getItems().stream().noneMatch(CountService::isBeforeWork)) {
      return "The work has begun, so the count cannot be changed any more.";
    }
    return order.getPieces().stream().anyMatch(Piece::isTooMuch) ? "Something was too much in the bag. Please ask the customer about that first." : null;
  }

  private static boolean isClosedBag(LaundryOrder order) {
    return order.getStatus() == OrderStatus.picked_up || order.getStatus() == OrderStatus.in_shop;
  }

  private static boolean isBeforeWork(OrderItem item) {
    return item.getPart().getStep().compareTo(PartStep.sorted) <= 0;
  }

  private static List<Piece> counted(LaundryOrder order, OrderItem item) {
    return order.getPieces().stream().filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark())).toList();
  }

  /** Nobody has looked at them more closely, so nobody misses a photo or an answer. What the shop did not find goes first. */
  private static List<Piece> canGo(LaundryOrder order, OrderItem item) {
    return counted(order, item).stream()
        .filter(piece -> piece.getMark() == PieceMark.missing || piece.getMark() == null && piece.getPhotos().isEmpty() && piece.getConditions().isEmpty() && piece.getQuestions().isEmpty())
        .sorted(Comparator.comparing(piece -> piece.getMark() != PieceMark.missing)).toList();
  }
}
