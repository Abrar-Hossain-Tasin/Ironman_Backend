package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.delivery.CountRequest;
import com.ironman.dto.delivery.DoorStopResponse;
import com.ironman.dto.delivery.HandoverRequest;
import com.ironman.dto.delivery.MyDayResponse;
import com.ironman.dto.delivery.NobodyHomeRequest;
import com.ironman.dto.delivery.Tap;
import com.ironman.dto.delivery.TapRequest;
import com.ironman.dto.payment.Money;
import com.ironman.model.AgreedHow;
import com.ironman.model.CountKind;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderNote;
import com.ironman.model.OrderStatus;
import com.ironman.model.PaidWith;
import com.ironman.model.Piece;
import com.ironman.model.PieceCount;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderNoteRepository;
import com.ironman.repository.PieceCountRepository;
import com.ironman.repository.PieceRepository;
import com.ironman.repository.StopRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What a delivery man does at a door. Only his own visits; somebody else's gets the same answer as one that does not exist. */
@Service
@RequiredArgsConstructor
public class DoorService {
  /** So long he waits, and he calls twice. */
  /** Two taps in one second are one call. */
  private static final Duration BETWEEN_CALLS = Duration.ofMinutes(1);

  private final PrincipalService principalService;
  private final StopRepository stopRepository;
  private final LaundryOrderRepository orderRepository;
  private final PieceCountRepository countRepository;
  private final PieceRepository pieceRepository;
  private final OrderNoteRepository noteRepository;
  private final PhoneActionService phoneActions;
  private final BookingService bookingService;
  private final CouponService couponService;
  private final OrderSteps orderSteps;
  private final MoneyService moneyService;
  private final PaymentService paymentService;
  private final ParcelService parcelService;
  private final NotificationService notificationService;

  /** @param wanted a later day. Empty: today, with everything that is left over */
  @Transactional(readOnly = true)
  public MyDayResponse myDay(LocalDate wanted) {
    User me = principalService.currentUser();
    LocalDate today = ShopTime.today();
    boolean later = wanted != null && wanted.isAfter(today);
    LocalDate day = later ? wanted : today;
    var stops = stopRepository.findOfDeliveryMan(me.getId(), later ? day : LocalDate.EPOCH, day, StopState.NOT_FINISHED,
        ShopTime.startOf(later ? day.plusDays(1) : today));
    var money = moneyService.of(stops.stream().map(Stop::getOrder).toList());
    return new MyDayResponse(day,
        stops.stream().filter(DoorService::hasSomethingToDo).map(stop -> shown(stop, money.get(stop.getOrder().getId()))).toList(),
        Stream.concat(orderRepository.findCollectedBy(me.getId(), OrderStatus.picked_up).stream().map(MyDayResponse.Bag::from),
            phoneActions.bagsWithoutAnOrder(me).stream().map(MyDayResponse.Bag::from)).toList(),
        orderRepository.findParcelsToBringBack(me.getId()).stream().map(MyDayResponse.Parcel::from).toList());
  }

  @Transactional(readOnly = true)
  public DoorStopResponse myStop(UUID id) {
    Stop stop = stopRepository.findById(id).orElseThrow(DoorService::notFound);
    return shown(checked(stop));
  }

  /** This visit is next. If he was on the way to another one, that one waits again. */
  @Transactional
  public DoorStopResponse onMyWay(UUID id, TapRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (phoneActions.isNew(request.tap(), "on_my_way", stop) && isOpen(stop).getState() == StopState.planned) {
      User me = stop.getDeliveryMan();
      for (UUID other : stopRepository.findIdsByDeliveryManIdAndState(me.getId(), StopState.on_the_way)) {
        Stop before = lock(other);
        if (before.getState() != StopState.on_the_way || !isWith(me, before)) {
          continue; // finished in this moment, or given to somebody else
        }
        if (before.isAtTheSameDoorAs(stop)) {
          continue; // one way for both, and nobody goes to another customer first
        }
        Instant leftAt = before.getOnTheWayAt();
        before.setState(StopState.planned);
        before.setOnTheWayAt(null);
        if (before.getKind() == StopKind.pickup) {
          orderSteps.to(before.getOrder(), OrderStatus.pickup_planned, me, Instant.now(), null);
        }
        tellNotYet(before, leftAt, me.getFullName() + " goes to another customer first.");
      }
      Instant when = request.tap().when();
      stop.setState(StopState.on_the_way);
      stop.setOnTheWayAt(when);
      showOnTheWay(stop, when);
      if (when.isBefore(Instant.now().minus(MessageKind.on_the_way.getUsefulFor()))) {
        return shown(stop); // hours later nobody needs that message
      }
      notificationService.notifyUser(stop.getOrder().getCustomer(), MessageKind.on_the_way, stop.getOrder(), null,
          me.getFullName() + " is on the way to you",
          (stop.getKind() == StopKind.pickup ? "To collect the clothes of " : "To bring back ") + stop.getOrder().getOrderNumber() + ".");
    }
    return shown(stop);
  }

  @Transactional
  public DoorStopResponse arrived(UUID id, TapRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (phoneActions.isNew(request.tap(), "arrived", stop) && isOpen(stop).getState() != StopState.arrived) {
      Instant when = notBefore(stop.getOnTheWayAt(), request.tap().when());
      stop.setState(StopState.arrived);
      stop.setArrivedAt(when);
      showOnTheWay(stop, when);
    }
    return shown(stop);
  }

  /** Tapped at the wrong visit, or too early. First he is not at the door any more, and then not on the way. */
  @Transactional
  public DoorStopResponse oneStepBack(UUID id, TapRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (!phoneActions.isNew(request.tap(), "one_step_back", stop) || isOpen(stop).getState() == StopState.planned) {
      return shown(stop);
    }
    User me = stop.getDeliveryMan();
    LaundryOrder order = stop.getOrder();
    Instant leftAt = stop.getOnTheWayAt();
    Instant when = notBefore(stop.getArrivedAt() == null ? leftAt : stop.getArrivedAt(), request.tap().when());
    boolean stillOnTheWay = stop.getState() == StopState.arrived && leftAt != null
        && stopRepository.findIdsByDeliveryManIdAndState(me.getId(), StopState.on_the_way).isEmpty();
    stop.setArrivedAt(null);
    if (stillOnTheWay) {
      stop.setState(StopState.on_the_way);
      return shown(stop);
    }
    stop.setState(StopState.planned);
    stop.setOnTheWayAt(null);
    if (stop.getKind() == StopKind.pickup) {
      orderSteps.to(order, OrderStatus.pickup_planned, me, when, "Tapped by mistake. Nobody was on the way yet");
    }
    tellNotYet(stop, leftAt, me.getFullName() + " tapped by mistake and is not on the way to you yet.");
    return shown(stop);
  }

  /** Who has read that he is on the way does not wait at the door for nothing. */
  private void tellNotYet(Stop stop, Instant leftAt, String why) {
    LaundryOrder order = stop.getOrder();
    if (leftAt != null && notificationService.wasTold(order, MessageKind.on_the_way, leftAt)) {
      notificationService.notifyUser(order.getCustomer(), MessageKind.on_the_way, order, null, "Not on the way yet: " + order.getOrderNumber(),
          why + (stop.getDay().isBefore(ShopTime.today()) ? "" : " Your time stays as it was: " + StopService.timeOf(stop) + "."));
    }
  }

  /** The time, the place and both calls stay with the visit. The customer chooses a new time. */
  @Transactional
  public DoorStopResponse nobodyHome(UUID id, NobodyHomeRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (!phoneActions.isNew(request.tap(), "nobody_home", stop)) {
      return shown(stop);
    }
    if (isOpen(stop).getState() != StopState.arrived) {
      throw new BadRequestException("Please tap \"I am here\" first.");
    }
    Instant when = notBefore(stop.getArrivedAt(), request.tap().when());
    if (request.firstCallAt() == null || request.secondCallAt() == null) {
      throw new BadRequestException("Please call twice first.");
    }
    if (request.secondCallAt().isBefore(request.firstCallAt().plus(BETWEEN_CALLS))) {
      throw new BadRequestException("Please wait one minute between the two calls.");
    }
    int minutes = stop.getOrder().getSettings().getDoorWaitMinutes();
    if (when.isBefore(stop.getArrivedAt().plus(Duration.ofMinutes(minutes)))) {
      throw new BadRequestException("Please wait " + minutes + (minutes == 1 ? " minute" : " minutes") + " at the door. Maybe somebody still comes.");
    }
    stop.setState(StopState.nobody_home);
    stop.setFirstCallAt(earlier(request.tap().corrected(request.firstCallAt()), when));
    stop.setSecondCallAt(earlier(request.tap().corrected(request.secondCallAt()), when));
    stop.setShopAtFault(wasOutsideTheWindow(stop, when));
    finish(stop, when, request.latitude(), request.longitude());
    LaundryOrder order = stop.getOrder();
    orderSteps.missed(stop, stop.getDeliveryMan(), when);

    boolean pickup = stop.getKind() == StopKind.pickup;
    notificationService.notifyUser(order.getCustomer(), MessageKind.nobody_home, order, stop.getId(), "Nobody was home",
        stop.getDeliveryMan().getFullName() + " was at your door for " + order.getOrderNumber() + " and called twice. "
            + "Please choose a new time" + (order.nextTripCost(stop.getKind()).signum() == 0 ? ", it is free." : "."));
    notificationService.notifyAdmins(MessageKind.nobody_home, order, stop.getId(), "Nobody home: " + order.getOrderNumber(),
        (pickup ? "Pickup" : "Return") + ", " + StopService.timeOf(stop) + ", " + stop.getDeliveryMan().getFullName() + "."
            + (stop.isShopAtFault() ? " We came outside the time that was promised." : ""));
    return shown(stop);
  }

  /** Both sides agree on the pieces and on the total. From here on every piece exists by itself. */
  @Transactional
  public DoorStopResponse count(UUID id, CountRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (!phoneActions.isNew(request.tap(), "door_count", stop)) {
      return shown(stop);
    }
    if (isOpen(stop).getKind() != StopKind.pickup) {
      throw new BadRequestException("Clothes are counted when they are collected.");
    }
    if (request.agreedHow() == AgreedHow.call || (request.agreedHow() == AgreedHow.slip) == isEmpty(request.slipNumber())) {
      throw new BadRequestException("The customer says yes on this phone, or signs a slip. A slip needs its number.");
    }
    LaundryOrder order = stop.getOrder();
    int booked = order.pieceCount();
    Map<OrderItem, Integer> counted = countedLines(order, request);
    int pieces = counted.values().stream().mapToInt(Integer::intValue).sum();
    if (pieces == 0) {
      throw new BadRequestException("Without a piece there is nothing to collect. Please call the shop.");
    }

    var services = PriceRule.services(counted.entrySet().stream()
        .map(line -> new PriceRule.Line(line.getValue(), line.getKey().getUnitPrice())).toList());
    var bill = PriceRule.bill(order, services, couponService.recount(order, services));
    if (bill.total().compareTo(request.total()) != 0) {
      if (request.tap().cameLate()) {
        // The clothes are with him, and the customer has said yes to the other amount. The office calls
        phoneActions.lookAtIt(request.tap(), request, "The customer said yes to " + MoneyService.text(request.total())
            + ", but it is " + MoneyService.text(bill.total()) + ".");
      } else {
        throw new BadRequestException("The total is " + MoneyService.text(bill.total())
            + ". Please load the page again and show it to the customer.");
      }
    }
    Instant when = notBefore(stop.getArrivedAt() == null ? stop.getOnTheWayAt() : stop.getArrivedAt(), request.tap().when());
    User me = stop.getDeliveryMan();

    var count = new PieceCount();
    count.setOrder(order);
    count.setKind(CountKind.door);
    count.setCountedBy(me);
    count.setAgreedName(request.agreedName().trim());
    count.setAgreedHow(request.agreedHow());
    count.setAgreedTotal(request.total());
    count.setSlipNumber(isEmpty(request.slipNumber()) ? null : request.slipNumber().trim().toUpperCase(Locale.ROOT));
    count.setCountedAt(when);
    counted.forEach((item, quantity) -> count.getLines().add(new PieceCount.Line(item, quantity)));
    order.getCounts().add(countRepository.save(count));
    counted.forEach((item, quantity) -> IntStream.range(0, quantity)
        .forEach(n -> order.getPieces().add(pieceRepository.save(new Piece(item)))));

    bill.writeInto(order);
    order.setBagNumber(request.bagNumber().toUpperCase(Locale.ROOT));
    order.setBagCount(request.bagCount());
    if (stop.getArrivedAt() == null) {
      stop.setArrivedAt(when);
    }
    stop.setState(StopState.done);
    finish(stop, when, request.latitude(), request.longitude());
    orderSteps.to(order, OrderStatus.picked_up, me, when, null);
    phoneActions.isDoneNow(stop, "door_count");

    String total = MoneyService.text(bill.total());
    notificationService.notifyUser(order.getCustomer(), MessageKind.count, order, stop.getId(), "We have your clothes: " + order.getOrderNumber(),
        pieces + (pieces == 1 ? " piece, " : " pieces, ") + total + ". Counted by " + me.getFullName() + ", agreed by "
            + count.getAgreedName() + ".");
    if (pieces != booked) {
      notificationService.notifyAdmins(MessageKind.count, order, stop.getId(), "Other count at the door: " + order.getOrderNumber(),
          pieces + " instead of " + booked + ". The total is now " + total + ".");
    }
    return shown(stop);
  }

  /** The parcel is given only for the whole amount, or if the owner allowed to pay later. Every taka is saved at once, with both names. */
  @Transactional
  public DoorStopResponse handOver(UUID id, HandoverRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (!phoneActions.isNew(request.tap(), "handover", stop)) {
      return shown(stop);
    }
    if (isOpen(stop).getKind() != StopKind.delivery) {
      throw new BadRequestException("Here clothes are collected. Nothing is handed over.");
    }
    LaundryOrder order = stop.getOrder();
    BigDecimal due = moneyService.of(order).dueNow().max(BigDecimal.ZERO);
    boolean late = request.tap().cameLate();
    if (due.compareTo(request.due()) != 0 && !late) {
      throw new BadRequestException("The amount is " + MoneyService.text(due) + " now. Please load the page again and tell the customer.");
    }
    BigDecimal cash = orZero(request.cash());
    BigDecimal bkash = orZero(request.bkash());
    if (isEmpty(request.transactionId()) != (bkash.signum() == 0)) {
      throw new BadRequestException("bKash needs its transaction number, and cash has none.");
    }
    boolean usedBefore = late && bkash.signum() > 0 && paymentService.isKnown(request.transactionId());
    if (usedBefore) {
      bkash = BigDecimal.ZERO;
    }
    BigDecimal rest = due.subtract(cash).subtract(bkash);
    if (rest.signum() < 0 && !late) {
      throw new BadRequestException("Only " + MoneyService.text(due) + " are due.");
    }
    if (rest.signum() > 0 && !order.isPayLater()) {
      if (!late) {
        throw new BadRequestException(MoneyService.text(rest) + " are still due. The parcel is given only for the whole amount.");
      }
      stop.setLessPaidReason(usedBefore ? "The bKash number was used before" : "His phone had no internet and showed another amount");
    }
    if (rest.signum() != 0 && late) {
      // The parcel is gone. What really came is written down, and the office talks to the customer
      phoneActions.lookAtIt(request.tap(), request, usedBefore ? "The bKash number " + request.transactionId().trim() + " was used before."
          : "The phone showed " + MoneyService.text(request.due()) + ", but " + MoneyService.text(due) + " were due.");
    }
    User me = stop.getDeliveryMan();
    String receiver = request.receivedBy().trim();
    Instant when = notBefore(stop.getArrivedAt() == null ? stop.getOnTheWayAt() : stop.getArrivedAt(), request.tap().when());
    paymentService.takenAtTheDoor(stop, PaidWith.cash, cash, null, receiver, when);
    paymentService.takenAtTheDoor(stop, PaidWith.bkash, bkash, request.transactionId(), receiver, when);
    if (stop.getArrivedAt() == null) {
      stop.setArrivedAt(when);
    }
    stop.setState(StopState.done);
    stop.setReceivedByName(receiver);
    finish(stop, when, request.latitude(), request.longitude());
    orderSteps.to(order, OrderStatus.delivered, me, when, null);
    int later = (int) order.getPieces().stream().filter(Piece::isInTheShop).count();

    String paid = (cash.signum() > 0 ? " " + MoneyService.text(cash) + " paid in cash." : "")
        + (bkash.signum() > 0 ? " " + MoneyService.text(bkash) + " with bKash, we look up the number." : "")
        + (rest.signum() > 0 ? " " + MoneyService.text(rest) + " are still due." : "");
    notificationService.notifyUser(order.getCustomer(), paid.isEmpty() ? MessageKind.delivered : MessageKind.payment, order, stop.getId(),
        "Delivered: " + order.getOrderNumber(), me.getFullName() + " gave the parcel to " + receiver + "." + paid
            + (later > 0 ? " " + later + (later == 1 ? " piece follows, " : " pieces follow, ") + "this trip is free." : "") + " Your receipt is on the page of the order.");
    if (rest.signum() > 0 && !order.isPayLater()) {
      notificationService.notifyUser(me, MessageKind.payment_not_found, order, stop.getId(), "Not paid in full: " + order.getOrderNumber(),
          (usedBefore ? "The bKash number " + request.transactionId().trim() + " was used before. "
              : "Your phone showed " + MoneyService.text(request.due()) + ", but " + MoneyService.text(due) + " were due. ")
              + MoneyService.text(rest) + " are still due. The office has it on its list and calls the customer.");
    }
    parcelService.offerRest(order, me);
    return shown(stop);
  }

  /** The customer cannot pay the whole amount. The parcel goes back to the shop, and the customer chooses a new time. */
  @Transactional
  public DoorStopResponse notPaid(UUID id, TapRequest request) {
    Stop stop = lockMine(id, request.tap());
    if (!phoneActions.isNew(request.tap(), "not_paid", stop)) {
      return shown(stop);
    }
    LaundryOrder order = isOpen(stop).getOrder();
    BigDecimal due = moneyService.of(order).dueNow();
    if (stop.getKind() != StopKind.delivery || due.signum() <= 0) {
      throw new BadRequestException("Nothing has to be paid here.");
    }
    Instant when = notBefore(stop.getArrivedAt() == null ? stop.getOnTheWayAt() : stop.getArrivedAt(), request.tap().when());
    if (stop.getArrivedAt() == null) {
      stop.setArrivedAt(when);
    }
    stop.setState(StopState.not_paid);
    finish(stop, when, null, null);
    orderSteps.missed(stop, stop.getDeliveryMan(), when);
    notificationService.notifyUser(order.getCustomer(), MessageKind.not_paid, order, stop.getId(), "Your parcel goes back to the shop: " + order.getOrderNumber(),
        MoneyService.text(due) + " have to be paid first, in cash or with bKash. Please choose a new time"
            + (order.nextTripCost(StopKind.delivery).signum() == 0 ? ", it is free." : "."));
    notificationService.notifyAdmins(MessageKind.not_paid, order, stop.getId(), "Not paid: " + order.getOrderNumber(),
        MoneyService.text(due) + " were not there. " + stop.getDeliveryMan().getFullName() + " brings the parcel back to the shop.");
    return shown(stop);
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private Map<OrderItem, Integer> countedLines(LaundryOrder order, CountRequest request) {
    Map<UUID, Integer> given = new HashMap<>();
    request.lines().forEach(line -> given.put(line.itemId(), line.quantity()));
    var booked = List.copyOf(order.getItems());
    // The office can have changed the clothes since a phone without internet has loaded them. What it did not show, he has not counted there
    boolean allKnown = booked.stream().map(OrderItem::getId).collect(Collectors.toSet()).containsAll(given.keySet());
    boolean allCounted = request.tap().cameLate() || booked.stream().allMatch(item -> item.getQuantity() == 0 || given.containsKey(item.getId()));
    if (given.size() != request.lines().size() || !allKnown || !allCounted) {
      throw new BadRequestException("Please load the page again and count every line.");
    }
    Map<OrderItem, Integer> counted = new LinkedHashMap<>();
    booked.forEach(item -> counted.put(item, given.getOrDefault(item.getId(), 0)));
    if (request.more() != null && !request.more().isEmpty()) {
      request.more().forEach(line -> counted.put(bookingService.addLineAtTheDoor(order, line), line.quantity()));
      orderRepository.flush(); // the new lines get their ids
    }
    return counted;
  }

  /** First the order, then the visit: whoever comes second sees what the first one did. */
  /** A tap that is sent again gets its answer also after midnight, when the finished visit is not on his list any more. */
  private Stop lockMine(UUID id, Tap tap) {
    Stop stop = lock(id);
    boolean sentAgain = stop.getFinishedAt() != null && isWith(principalService.currentUser(), stop) && phoneActions.hasDone(tap, stop);
    return sentAgain ? stop : checked(stop);
  }

  private Stop lock(UUID id) {
    stopRepository.findOrdersOf(List.of(id)).forEach(orderRepository::findForUpdate);
    return stopRepository.findById(id).orElseThrow(DoorService::notFound);
  }

  private static boolean isWith(User man, Stop stop) {
    return stop.getDeliveryMan() != null && stop.getDeliveryMan().getId().equals(man.getId());
  }

  private Stop checked(Stop stop) {
    if (stop.getState() == StopState.cancelled && isWith(principalService.currentUser(), stop)) {
      throw new NotFoundException("This order was cancelled in the meantime. If you have clothes or money of it, please call the office.");
    }
    boolean over = stop.getState() == StopState.cancelled
        || stop.getFinishedAt() != null && stop.getFinishedAt().isBefore(ShopTime.startOf(ShopTime.today()));
    if (!isWith(principalService.currentUser(), stop) || over) {
      throw notFound();
    }
    return stop;
  }

  private static Stop isOpen(Stop stop) {
    if (!StopState.NOT_FINISHED.contains(stop.getState())) {
      throw new BadRequestException("This visit is already over.");
    }
    if (stop.getKind() == StopKind.delivery && !stop.getOrder().hasLeftWith(stop)) {
      throw new BadRequestException("The parcel is not with you yet.");
    }
    return stop;
  }

  private void showOnTheWay(Stop stop, Instant when) {
    if (stop.getKind() == StopKind.pickup) {
      orderSteps.to(stop.getOrder(), OrderStatus.on_the_way_to_pickup, stop.getDeliveryMan(), when, null);
    }
  }

  private static void finish(Stop stop, Instant when, BigDecimal latitude, BigDecimal longitude) {
    stop.setFinishedAt(when);
    stop.setFinishedLatitude(latitude);
    stop.setFinishedLongitude(longitude);
  }

  /** He came after the promised time, or he left before it had begun. Then the next visit is free. */
  private static boolean wasOutsideTheWindow(Stop stop, Instant left) {
    return stop.getArrivedAt().isAfter(ShopTime.at(stop.getDay(), stop.getWindow().getEndsAt()))
        || left.isBefore(ShopTime.at(stop.getDay(), stop.getWindow().getStartsAt()));
  }

  /** Before the pickup there is nothing to bring back. */
  private static boolean hasSomethingToDo(Stop stop) {
    OrderStatus status = stop.getOrder().getStatus();
    return stop.getKind() == StopKind.pickup || status != OrderStatus.cancelled && !OrderStatus.BEFORE_PICKUP.contains(status);
  }

  private DoorStopResponse shown(Stop stop) {
    return shown(stop, moneyService.of(stop.getOrder()));
  }

  private DoorStopResponse shown(Stop stop, Money money) {
    UUID order = stop.getOrder().getId();
    return DoorStopResponse.from(stop, noteRepository.findByOrderIdOrderByCreatedAtDesc(order).stream().map(OrderNote::getBody).toList(),
        couponService.ofOrder(stop.getOrder()).map(DoorStopResponse.Coupon::from).orElse(null), money,
        stop.getKind() == StopKind.delivery && stop.getState() == StopState.done ? paymentService.cashTakenAt(stop) : null);
  }

  private static Instant notBefore(Instant earliest, Instant when) {
    return earliest != null && when.isBefore(earliest) ? earliest : when;
  }

  private static Instant earlier(Instant one, Instant other) {
    return one.isBefore(other) ? one : other;
  }

  private static BigDecimal orZero(BigDecimal amount) {
    return amount == null ? BigDecimal.ZERO : amount;
  }

  private static boolean isEmpty(String text) {
    return text == null || text.isBlank();
  }

  private static NotFoundException notFound() {
    return new NotFoundException("Visit not found");
  }
}
