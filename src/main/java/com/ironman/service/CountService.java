package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.dto.order.CountChangeRequest;
import com.ironman.dto.order.CountChangeResponse;
import com.ironman.dto.order.OrderItemRequest;
import com.ironman.dto.order.OrderResponse;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.Piece;
import com.ironman.model.PieceCount;
import com.ironman.model.PieceMark;
import com.ironman.model.ServiceCategory;
import com.ironman.model.StopKind;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PieceRepository;
import com.ironman.repository.ShopDayRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Deque;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The customer calls: "one shirt more", or "wash that one too". Possible from the booking until the work begins, with the customer's yes. */
@Service
@RequiredArgsConstructor
public class CountService {
  private final LaundryOrderRepository orderRepository;
  private final PieceRepository pieceRepository;
  private final ShopDayRepository dayRepository;
  private final OrderAccess orderAccess;
  private final PrincipalService principalService;
  private final PieceService pieceService;
  private final BookingService bookingService;
  private final CouponService couponService;
  private final SettingsService settingsService;
  private final SameDay sameDay;
  private final MoneyService moneyService;
  private final OrderSteps orderSteps;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  @Transactional(readOnly = true)
  public CountChangeResponse now(UUID id) {
    LaundryOrder order = orderAccess.load(id);
    String whyNot = whyNot(order);
    return new CountChangeResponse(whyNot, whyNot == null, order.itemsInUse().stream().map(item -> {
      int now = counted(order, item);
      boolean open = whyNot == null && item.getPart().isBeforeWork();
      return new CountChangeResponse.Line(item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(), item.getNotes(), now,
          open ? now - canGo(order, item) : now, open, item.getUnitPrice());
    }).toList());
  }

  @Transactional(readOnly = true)
  public CountChangeResponse.Total total(UUID id, CountChangeRequest request) {
    LaundryOrder order = orderAccess.load(id);
    Map<OrderItem, Integer> wanted = wanted(order, request);
    return new CountChangeResponse.Total(piecesOf(wanted, request), bill(order, wanted, request).total());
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
    String reason = request.reason() == null || request.reason().isBlank() ? null : request.reason().trim();
    int before = order.pieceCount();
    // One entry for the line, however many pieces it is about
    wanted.forEach((item, quantity) -> writeDown(order, item, counted(order, item), quantity, who, reason));
    if (isBooked(order)) {
      changeTheBooking(order, wanted, request, before);
    } else {
      changeThePieces(order, wanted, request);
    }
    order.getItems().stream().filter(item -> !wanted.containsKey(item)).forEach(item -> writeDown(order, item, 0, counted(order, item), who, reason));
    couponService.recount(order, bill.services());
    bill.writeInto(order);
    if (isBooked(order)) {
      int pieces = order.pieceCount();
      notificationService.notifyUser(order.getCustomer(), MessageKind.count, order, null, "Other clothes in your order: " + order.getOrderNumber(), text(pieces, bill, who));
    } else {
      PieceCount count = pieceService.officeCount(order, who, bill.total(), reason == null ? "The count was " + before + ", and the customer said another number" : reason);
      notificationService.notifyUser(order.getCustomer(), MessageKind.count, order, count.getId(), "New count for " + order.getOrderNumber(), text(PieceService.total(count), bill, who));
    }
    return moneyService.shown(order);
  }

  private static String text(int pieces, PriceRule.Bill bill, String who) {
    return pieces + (pieces == 1 ? " piece, " : " pieces, ") + MoneyService.text(bill.total()) + ". Agreed by " + who + " in a call.";
  }

  private void writeDown(LaundryOrder order, OrderItem item, int before, int now, String who, String reason) {
    if (before != now) {
      historyService.orderChanged(order.getId(), "order", order.getId(), "number_of_clothes", before + " × " + PieceService.nameOf(item), now + " × " + PieceService.nameOf(item),
          who + " agreed in a call" + (reason == null ? "" : ". " + reason));
    }
  }

  /** Nothing was handed over yet, so the lines of the booking change. The return day has to have room for what is more. */
  private void changeTheBooking(LaundryOrder order, Map<OrderItem, Integer> wanted, CountChangeRequest request, int before) {
    boolean isMore = piecesOf(wanted, request) > before;
    if (isMore) {
      dayRepository.open(order.getPromisedDay());
      dayRepository.findForUpdate(order.getPromisedDay()); // bookings for this day wait
    }
    wanted.forEach(OrderItem::setQuantity);
    more(request).forEach(line -> bookingService.addLineBeforeThePickup(order, line));
    orderRepository.flush();
    if (isMore) {
      mustHaveRoom(order);
    }
  }

  private void mustHaveRoom(LaundryOrder order) {
    LocalDate day = order.getPromisedDay();
    long limit = dayRepository.findById(day).orElseThrow().getPieceLimit();
    if (dayRepository.findBookedPieces(day, day).stream().mapToLong(ShopDayRepository.PiecesOfADay::getPieces).sum() > limit) {
      throw new BadRequestException("Too many pieces are promised for this return day already. Please move the return first, or take fewer pieces.");
    }
    if (order.isSameDay() && dayRepository.findSameDayPieces(day, day).stream().mapToLong(ShopDayRepository.PiecesOfADay::getPieces).sum() > settingsService.numbers().getSameDayPieces()) {
      throw new BadRequestException("Too many pieces are promised for the same day already. Please move the return first, or take fewer pieces.");
    }
  }

  /** In an open bag every garment has its tag already. One that was a "shirt" and is a "jacket" now keeps it. */
  private void changeThePieces(LaundryOrder order, Map<OrderItem, Integer> wanted, CountChangeRequest request) {
    var tags = new ArrayDeque<Integer>();
    wanted.forEach((item, quantity) -> piecesThatCanGo(order, item).stream().limit(Math.max(0, counted(order, item) - quantity)).forEach(piece -> {
      piece.neverCame();
      if (piece.getTagNumber() != null) {
        tags.add(piece.getTagNumber());
        piece.setTagNumber(null);
      }
    }));
    pieceRepository.flush(); // a tag is on one piece only
    wanted.forEach((item, quantity) -> add(order, item, quantity - counted(order, item), tags));
    for (OrderItemRequest line : more(request)) {
      OrderItem item = bookingService.addLineAtTheDoor(order, line);
      orderRepository.flush(); // it gets its id
      add(order, item, line.quantity(), tags);
    }
    if (!isClosedBag(order)) {
      if (order.getPieces().stream().noneMatch(Piece::isHere)) {
        throw new BadRequestException("Nothing would be left. Please stop the order instead.");
      }
      orderSteps.sortedAgain(order, principalService.currentUser());
    }
  }

  /** Both sides agreed on them, so they cost their price at once. */
  private void add(LaundryOrder order, OrderItem item, int howMany, Deque<Integer> tags) {
    for (int i = 0; i < howMany; i++) {
      Piece piece = Piece.foundInTheBag(item);
      piece.setMark(null);
      piece.setPrice(item.getUnitPrice());
      piece.setPriceReason(null);
      if (!isClosedBag(order)) {
        piece.setTagNumber(tags.isEmpty() ? pieceRepository.nextTag() : tags.poll());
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
    List<OrderItem> items = order.itemsInUse();
    if (given.size() != request.lines().size() || !given.keySet().equals(items.stream().map(OrderItem::getId).collect(Collectors.toSet()))) {
      throw new BadRequestException("Please load the page again and count every line.");
    }
    var wanted = new LinkedHashMap<OrderItem, Integer>();
    items.forEach(item -> wanted.put(item, given.get(item.getId())));
    wanted.forEach((item, quantity) -> {
      int now = counted(order, item);
      if (quantity != now && !item.getPart().isBeforeWork() || quantity < now - canGo(order, item)) {
        throw new BadRequestException(PieceService.nameOf(item) + ": the work has begun, so this number cannot be changed any more.");
      }
    });
    for (OrderItemRequest line : more(request)) {
      ServiceCategory service = bookingService.priceOf(line).getServiceCategory();
      OrderPart part = order.part(service.getPart());
      if (part != null && !part.isBeforeWork()) {
        throw new BadRequestException(service.getName() + ": the work has begun, so nothing can be added any more.");
      }
    }
    if (more(request).isEmpty() && wanted.entrySet().stream().allMatch(one -> one.getValue() == counted(order, one.getKey()))) {
      throw new BadRequestException("This is the count as it is.");
    }
    if (piecesOf(wanted, request) == 0) {
      throw new BadRequestException(isBooked(order) ? "Nothing would be left. Please cancel the order instead." : "Nothing would be left. Please stop the order instead.");
    }
    if (isBooked(order)) {
      var services = new ArrayList<ServiceCategory>();
      wanted.entrySet().stream().filter(one -> one.getValue() > 0).forEach(one -> services.add(one.getKey().getServiceCategory()));
      more(request).forEach(line -> services.add(bookingService.priceOf(line).getServiceCategory()));
      sameDay.fits(order, order.isSameDay(), services);
    }
    return wanted;
  }

  private PriceRule.Bill bill(LaundryOrder order, Map<OrderItem, Integer> wanted, CountChangeRequest request) {
    BigDecimal services = order.getServicesTotal();
    for (var one : wanted.entrySet()) {
      OrderItem item = one.getKey();
      int difference = one.getValue() - counted(order, item);
      services = difference > 0 || isBooked(order) ? services.add(item.getUnitPrice().multiply(BigDecimal.valueOf(difference)))
          : piecesThatCanGo(order, item).stream().limit(-difference).map(Piece::getPrice).reduce(services, BigDecimal::subtract);
    }
    for (OrderItemRequest line : more(request)) {
      services = services.add(bookingService.priceOf(line).getPrice().multiply(BigDecimal.valueOf(line.quantity())));
    }
    return PriceRule.bill(order, services, couponService.discountFor(order, services));
  }

  private static List<OrderItemRequest> more(CountChangeRequest request) {
    return request.more() == null ? List.of() : request.more();
  }

  private static int piecesOf(Map<OrderItem, Integer> wanted, CountChangeRequest request) {
    return wanted.values().stream().mapToInt(Integer::intValue).sum() + more(request).stream().mapToInt(OrderItemRequest::quantity).sum();
  }

  private static String whyNot(LaundryOrder order) {
    if (order.getStoppedAt() != null) {
      return "The work on this order was stopped, so its count stays.";
    }
    if (order.getStatus() == OrderStatus.cancelled) {
      return "This order is already cancelled.";
    }
    if (isBooked(order)) {
      return order.canMove(StopKind.pickup) ? null : "The delivery man is on the way to the customer. He counts the clothes at the door.";
    }
    if (!isClosedBag(order) && order.getStatus() != OrderStatus.sorted) {
      return "The work has begun, so the count cannot be changed any more.";
    }
    return order.getPieces().stream().anyMatch(Piece::isTooMuch) ? "Something was too much in the bag. Please ask the customer about that first." : null;
  }

  /** Nothing was handed over yet. */
  private static boolean isBooked(LaundryOrder order) {
    return order.getPickedUpAt() == null;
  }

  private static boolean isClosedBag(LaundryOrder order) {
    return order.getStatus() == OrderStatus.picked_up || order.getStatus() == OrderStatus.in_shop;
  }

  private static int counted(LaundryOrder order, OrderItem item) {
    return isBooked(order) ? item.getQuantity() : countedPieces(order, item).size();
  }

  private static int canGo(LaundryOrder order, OrderItem item) {
    return isBooked(order) ? item.getQuantity() : piecesThatCanGo(order, item).size();
  }

  private static List<Piece> countedPieces(LaundryOrder order, OrderItem item) {
    return order.getPieces().stream().filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark())).toList();
  }

  /** Nobody has looked at them more closely, so nobody misses a photo or an answer. What the shop did not find goes first. */
  private static List<Piece> piecesThatCanGo(LaundryOrder order, OrderItem item) {
    return countedPieces(order, item).stream()
        .filter(piece -> piece.getMark() == PieceMark.missing || piece.getMark() == null && piece.getPhotos().isEmpty() && piece.getConditions().isEmpty() && piece.getQuestions().isEmpty())
        .sorted(Comparator.comparing(piece -> piece.getMark() != PieceMark.missing)).toList();
  }
}
