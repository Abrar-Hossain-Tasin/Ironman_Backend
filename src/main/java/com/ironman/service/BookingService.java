package com.ironman.service;

import com.ironman.config.Right;
import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.ShopTime;
import com.ironman.dto.money.CreditResponse;
import com.ironman.dto.order.OrderItemRequest;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.order.PlaceOrderRequest;
import com.ironman.dto.order.QuoteRequest;
import com.ironman.dto.order.QuoteResponse;
import com.ironman.dto.order.RescheduleRequest;
import com.ironman.model.Address;
import com.ironman.model.Credit;
import com.ironman.model.Finish;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PaymentMethod;
import com.ironman.model.ServicePricing;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.TimeWindow;
import com.ironman.model.User;
import com.ironman.repository.AddressRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.ServicePricingRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The total, the booking, and what can still be changed before the pickup and before the return. */
@Service
@RequiredArgsConstructor
public class BookingService {
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final AddressRepository addressRepository;
  private final ServicePricingRepository servicePricingRepository;
  private final OrderAccess orderAccess;
  private final OrderSteps orderSteps;
  private final StopService stopService;
  private final SlotService slotService;
  private final SettingsService settingsService;
  private final CouponService couponService;
  private final CreditService creditService;
  private final SameDay sameDay;
  private final MoneyService moneyService;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  /** Customers ask for themselves, the office for somebody who calls. */
  @Transactional(readOnly = true)
  public QuoteResponse quote(QuoteRequest request, User customer) {
    var numbers = settingsService.numbers();
    var lines = new ArrayList<QuoteResponse.Line>();
    int days = 0;
    int hours = 0;
    var never = new LinkedHashSet<String>();
    for (OrderItemRequest item : request.items()) {
      ServicePricing price = priceOf(item);
      lines.add(new QuoteResponse.Line(price.getClothingType().getId(), price.getClothingType().getName(),
          price.getServiceCategory().getId(), price.getServiceCategory().getName(), item.quantity(), price.getPrice(),
          price.getPrice().multiply(BigDecimal.valueOf(item.quantity()))));
      days = Math.max(days, price.getServiceCategory().getServiceDays());
      Integer onTheSameDay = price.getServiceCategory().getSameDayHours();
      hours = Math.max(hours, onTheSameDay == null ? 0 : onTheSameDay);
      if (onTheSameDay == null) {
        never.add(price.getServiceCategory().getName());
      }
    }
    BigDecimal services = PriceRule.services(lines.stream().map(line -> new PriceRule.Line(line.quantity(), line.unitPrice())).toList());
    var coupon = couponService.check(request.couponCode(), services, customer);
    List<Credit> credits = creditService.usable(customer);
    boolean offered = numbers.isSameDayOn() && never.isEmpty();
    var bill = PriceRule.bill(services, numbers, offered && Boolean.TRUE.equals(request.sameDay()), BigDecimal.ZERO, coupon == null ? BigDecimal.ZERO : coupon.discount(),
        Boolean.FALSE.equals(request.useCredit()) ? BigDecimal.ZERO : CreditService.sum(credits));
    BigDecimal lost = CreditService.sum(needed(credits, bill.credit())).subtract(bill.credit());
    return new QuoteResponse(lines, bill.services(), bill.delivery(), numbers.getFreeDeliveryFrom(), bill.sameDay(), bill.discount(),
        coupon == null ? null : coupon.coupon().getCode(), bill.credit(), lost, credits.stream().map(credit -> CreditResponse.from(credit, false)).toList(), bill.total(), days,
        request.pickupDay() == null ? null : request.pickupDay().plusDays(days),
        !numbers.isSameDayOn() ? null : new QuoteResponse.SameDay(offered ? hours : null, PriceRule.sameDay(services, numbers), List.copyOf(never)));
  }

  @Transactional
  public OrderResponse book(PlaceOrderRequest request, User customer) {
    User who = principalService.currentUser();
    if (request.key() != null) {
      var before = orderRepository.findByCustomerIdAndBookingKey(customer.getId(), request.key());
      if (before.isPresent()) {
        return moneyService.shown(before.get());
      }
    }
    var order = new LaundryOrder();
    order.setBookingKey(request.key());
    order.setCustomer(customer);
    order.setBookedBy(who);
    order.setSettings(settingsService.numbers());
    order.setSpecialInstructions(cleaned(request.specialInstructions()));
    order.setPaymentMethod(request.paymentMethod() == null ? PaymentMethod.cod : request.paymentMethod());
    request.items().forEach(item -> addLine(order, item));

    Stop pickup = addVisit(order, StopKind.pickup, addressOf(customer, request.pickupAddressId()), request.pickupDay(), request.pickupWindowId());
    addVisit(order, StopKind.delivery, addressOf(customer, request.deliveryAddressId()), request.returnDay(), request.returnWindowId());
    order.setSameDay(sameDay.fits(order, order.getSettings().isSameDayOn()));
    order.setPromisedDay(request.returnDay());

    BigDecimal services = PriceRule.services(order.getItems().stream()
        .map(item -> new PriceRule.Line(item.getQuantity(), item.getUnitPrice())).toList());
    var coupon = couponService.take(request.couponCode(), services, customer);
    List<Credit> credits = Boolean.FALSE.equals(request.useCredit()) ? List.of() : creditService.usable(customer);
    PriceRule.bill(services, order.getSettings(), order.isSameDay(), BigDecimal.ZERO, coupon == null ? BigDecimal.ZERO : coupon.discount(), CreditService.sum(credits)).writeInto(order);
    order.setCouponCode(coupon == null ? null : coupon.coupon().getCode());
    if (order.getTotalAmount().compareTo(request.total()) != 0) {
      throw new BadRequestException("The price has changed. The total is now " + MoneyService.text(order.getTotalAmount())
          + ". Please check it and book again.");
    }

    // The number comes last, because all bookings of this day wait for each other from here on
    order.setOrderNumber(orderRepository.nextNumber());
    orderRepository.saveAndFlush(order);
    order.getCredits().addAll(needed(credits, order.getCreditAmount()));
    order.spreadCredits();
    orderSteps.booked(order, who);
    stopService.showInOrder(pickup, null);
    couponService.redeem(coupon, order);
    stopService.tellAboutNewVisits(order);
    int pieces = order.getItems().stream().mapToInt(OrderItem::getQuantity).sum();
    notificationService.notifyAdmins(MessageKind.booked, order, order.getId(), "New order " + order.getOrderNumber(),
        customer.getFullName() + (who.equals(customer) ? " booked for " : " booked by phone with " + who.getFullName() + " for ") + MoneyService.text(order.getTotalAmount()) + ". Pickup " + StopService.timeOf(pickup) + "."
            + (order.isSameDay() ? " It comes back on the same day." : ""));
    if (order.isSameDay()) {
      notificationService.notifyShiftLeads(MessageKind.booked, order, order.getId(), "For the same day: " + order.getOrderNumber(),
          pieces + (pieces == 1 ? " piece." : " pieces.") + "\nPickup: " + StopService.timeOf(pickup) + ".\nReturn: " + StopService.timeOf(order.visit(StopKind.delivery)) + ".");
    }
    notificationService.notifyUser(customer, MessageKind.booked, order, order.getId(), "Your order " + order.getOrderNumber(),
        pieces + (pieces == 1 ? " piece, " : " pieces, ") + MoneyService.text(order.getTotalAmount()) + ".\n"
            // An SMS is paid by its length, and the customer has just heard the rest on the phone
            + (order.isBookedInACallFor(customer) ? "Pickup: " + StopService.timeOf(pickup) + "." : visitsOf(order)));
    return moneyService.shown(order);
  }

  /** The credits that this much takes, the one that ends first in front. */
  private static List<Credit> needed(List<Credit> credits, BigDecimal used) {
    var needed = new ArrayList<Credit>();
    BigDecimal left = used;
    for (Credit credit : credits) {
      if (left.signum() <= 0) {
        break;
      }
      needed.add(credit);
      left = left.subtract(credit.getAmount());
    }
    return needed;
  }

  /** Another time or address for the pickup, the return or both. */
  @Transactional
  public OrderResponse move(UUID id, RescheduleRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(id);
    User who = principalService.currentUser();
    if (request.pickup() == null && request.delivery() == null) {
      throw new BadRequestException("Please choose a new time or another address.");
    }
    SameDay.Plan before = SameDay.Plan.of(order.visit(StopKind.delivery));
    String times = exactTimesOf(order);
    if (request.pickup() != null) {
      moveVisit(order, StopKind.pickup, request.pickup(), who, request.reason());
    }
    if (request.delivery() != null) {
      moveVisit(order, StopKind.delivery, request.delivery(), who, request.reason());
      if (order.serviceIsNotFinished()) {
        order.setPromisedDay(order.visit(StopKind.delivery).getDay());
      }
    }
    if (!times.equals(exactTimesOf(order))) {
      orderSteps.event(order, "new_time", visitsOf(order).replace("\n", " "), who);
    }
    boolean own = who.getId().equals(order.getCustomer().getId());
    String price = "";
    if (order.getPickedUpAt() != null) {
      price = sameDay.movedAfterThePickup(order, before, own || Boolean.TRUE.equals(request.customersWish()));
    } else if (!times.equals(exactTimesOf(order)) && (request.pickup() != null || order.isSameDay())) {
      price = sameDay.movedBeforeThePickup(order, before);
    }
    notificationService.notifyUser(order.getCustomer(), own ? MessageKind.own_change : MessageKind.new_time, order, null,
        "New time for " + order.getOrderNumber(), visitsOf(order) + price);
    return moneyService.shown(order);
  }

  private static String days(int days) {
    return days + (days == 1 ? " working day" : " working days");
  }

  private static String visitsOf(LaundryOrder order) {
    String pickup = order.getPickedUpAt() == null ? "Pickup: " + StopService.visitText(order.visit(StopKind.pickup)) + ".\n" : "";
    return pickup + "Return: " + StopService.timeOf(order.visit(StopKind.delivery)) + ".";
  }

  private void moveVisit(LaundryOrder order, StopKind kind, RescheduleRequest.Visit wish, User who, String reason) {
    Stop visit = order.visit(kind);
    if (!order.canMove(kind)) {
      throw new BadRequestException(kind == StopKind.pickup
          ? "The pickup cannot be moved any more, because the delivery man is on the way or was already there. Please call us."
          : "The return cannot be moved any more, because the parcel has left the shop. Please call us.");
    }
    LocalDate day = wish.day() == null ? visit.getDay() : wish.day();
    int windowId = wish.windowId() == null ? visit.getWindow().getId() : wish.windowId();
    boolean sameTime = day.equals(visit.getDay()) && windowId == visit.getWindow().getId();
    if (StopState.MISSED.contains(visit.getState()) || kind == StopKind.delivery && order.restNeedsTime()) {
      goAgain(order, visit, wish, who, cleaned(reason));
      return;
    }
    if (sameTime && wish.addressId() == null) {
      throw new BadRequestException("This is the time that is already planned.");
    }
    User before = visit.getDeliveryMan();
    String timeBefore = StopService.timeOf(visit);
    String exactTimeBefore = exactTimeOf(visit);
    boolean askTheUsualMan = !day.equals(visit.getDay()) || before == null;
    String why = cleaned(reason) != null ? cleaned(reason)
        : who.getId().equals(order.getCustomer().getId()) ? "Moved by the customer" : "Moved by the office";

    if (!sameTime) {
      TimeWindow window = slotService.window(day, windowId);
      if (order.getStopAgreedAt() == null && !ShopTime.at(day, window.getStartsAt()).isAfter(ShopTime.at(visit.getDay(), visit.getWindow().getStartsAt()))) {
        throw new BadRequestException("A visit can only be moved to a later time.");
      }
      visit.setDay(day);
      visit.setWindow(window);
      historyService.orderChanged(order.getId(), "stop", visit.getId(), "time", exactTimeBefore, exactTimeOf(visit), why);
    }
    if (wish.addressId() != null) {
      UUID areaBefore = visit.getArea().getId();
      visit.goTo(addressOf(order.getCustomer(), wish.addressId()));
      askTheUsualMan |= !visit.getArea().getId().equals(areaBefore);
      historyService.orderChanged(order.getId(), "stop", visit.getId(), "address", null, null, why);
    }
    if (askTheUsualMan) {
      stopService.offerToUsualMan(visit);
      User now = visit.getDeliveryMan();
      if (before != null && (now == null || !now.getId().equals(before.getId()))) {
        historyService.orderChanged(order.getId(), "stop", visit.getId(), "delivery_man", before.getFullName(), now == null ? null : now.getFullName(), why);
      }
    }
    stopService.showInOrder(visit, null);
    stopService.tellAboutMovedVisit(visit, before, timeBefore);
  }

  /** One more trip after a visit that did not work out, or for the pieces that come later. The visit before stays as it was. */
  private void goAgain(LaundryOrder order, Stop before, RescheduleRequest.Visit wish, User who, String reason) {
    if (wish.day() == null || wish.windowId() == null) {
      throw new BadRequestException("Please choose a new day and time.");
    }
    BigDecimal price = order.nextTripCost(before.getKind());
    boolean letOff = price.signum() > 0 && Boolean.TRUE.equals(wish.free()) && principalService.may(Right.PLAN_WORK);
    BigDecimal cost = letOff ? BigDecimal.ZERO : price;
    if (cost.compareTo(wish.cost() == null ? BigDecimal.ZERO : wish.cost()) != 0) {
      throw new BadRequestException("One more trip costs " + MoneyService.text(cost) + ". Please check it and choose again.");
    }
    var visit = new Stop();
    visit.setOrder(order);
    visit.setKind(before.getKind());
    visit.setTripNumber(before.getTripNumber() + 1);
    visit.setDay(wish.day());
    visit.setWindow(slotService.window(wish.day(), wish.windowId()));
    visit.setCharge(cost);
    if (wish.addressId() == null) {
      visit.goToSamePlaceAs(before);
    } else {
      visit.goTo(addressOf(order.getCustomer(), wish.addressId()));
    }
    stopService.offerToUsualMan(visit);
    order.getStops().add(visit);
    if (cost.signum() > 0) {
      PriceRule.bill(order.getServicesTotal(), order.getSettings(), order.paysForSameDay(), order.getExtraTripCharge().add(cost), order.getDiscountAmount(),
          order.creditsTogether()).writeInto(order);
    }
    orderRepository.flush();
    if (letOff) {
      historyService.orderChanged(order.getId(), "stop", visit.getId(), "trip_charge", price.stripTrailingZeros().toPlainString(), "0", reason == null ? "The office lets the customer off" : reason);
    }
    stopService.showInOrder(visit, null);
    stopService.tellAboutMovedVisit(visit, null, null);
    if (who.getId().equals(order.getCustomer().getId())) {
      notificationService.notifyAdmins(MessageKind.new_time, order, visit.getId(), "New time for " + order.getOrderNumber(),
          (visit.getKind() == StopKind.pickup ? "Pickup " : "Return ") + StopService.timeOf(visit) + ".");
    }
  }

  /** Free, because nothing has been handed over. The visits disappear from the lists of the delivery men. */
  @Transactional
  public OrderResponse cancel(UUID id, String reason) {
    LaundryOrder order = orderAccess.loadForUpdate(id);
    User who = principalService.currentUser();
    if (!order.canCancel()) {
      throw new BadRequestException(order.getStatus() == OrderStatus.cancelled ? "This order is already cancelled."
          : "The clothes are already with us. Please call us, then we stop the work.");
    }
    order.getStops().stream().filter(stop -> StopState.NOT_FINISHED.contains(stop.getState())).forEach(stop -> {
      stopService.tellAboutCancelledVisit(stop);
      stop.setState(StopState.cancelled);
    });
    order.setCancelledBy(who);
    order.setCancelReason(cleaned(reason));
    orderSteps.to(order, OrderStatus.cancelled, who, Instant.now(), reason);
    couponService.giveBack(order);
    creditService.giveBack(order);
    var money = moneyService.of(order);
    BigDecimal unchecked = money.notChecked();
    BigDecimal paid = money.paid().subtract(unchecked);
    String paidBefore = paid.signum() > 0 ? MoneyService.text(paid) + " were paid before the order was cancelled. " : "";
    String toCheck = unchecked.signum() > 0 ? "Please check bKash. If the " + MoneyService.text(unchecked) + " are there, they have to go back to the customer." : "";
    if (!paidBefore.isEmpty() || !toCheck.isEmpty()) {
      notificationService.notifyAccounts(paidBefore.isEmpty() ? MessageKind.to_check : MessageKind.give_back, order, order.getId(),
          (paidBefore.isEmpty() ? "Cancelled, bKash not checked: " : "Money to give back: ") + order.getOrderNumber(), (paidBefore + toCheck).trim());
    }
    boolean own = who.getId().equals(order.getCustomer().getId());
    if (own) {
      notificationService.notifyAdmins(MessageKind.cancelled, order, order.getId(), "Cancelled: " + order.getOrderNumber(),
          "The customer cancelled before the pickup.");
    }
    notificationService.notifyUser(order.getCustomer(), own ? MessageKind.own_change : MessageKind.cancelled, order, null,
        "Order " + order.getOrderNumber() + " is cancelled",
        paid.signum() == 0 && unchecked.signum() == 0 ? "Nothing has to be paid."
            : ((paid.signum() > 0 ? "Your " + MoneyService.text(paid) + " come back within " + days(order.getSettings().getRefundDays()) + ". " : "")
                + (unchecked.signum() > 0 ? "We are still checking your bKash payment of " + MoneyService.text(unchecked) + ". If we find it, you get it back within " + days(order.getSettings().getRefundDays()) + "." : "")).trim());
    return moneyService.shown(order);
  }

  // ── The parts of an order ────────────────────────────────────────────────────

  /** The office adds it for a customer who calls. */
  OrderItem addLineBeforeThePickup(LaundryOrder order, OrderItemRequest request) {
    return addLine(order, request);
  }

  /** Pieces that the customer gives as well, although they were not booked. Nothing was booked, so the line says 0. */
  OrderItem addLineAtTheDoor(LaundryOrder order, OrderItemRequest request) {
    OrderItem line = addLine(order, request);
    line.setQuantity(0);
    sameDay.canBeAdded(order, line.getServiceCategory());
    return line;
  }

  /** The same for something that nobody counted at the door. The office asks the customer, and then the day as well. */
  OrderItem addLineInTheShop(LaundryOrder order, OrderItemRequest request) {
    OrderItem line = addLine(order, request);
    line.setQuantity(0);
    return line;
  }

  private OrderItem addLine(LaundryOrder order, OrderItemRequest request) {
    ServicePricing price = priceOf(request);
    PartKind kind = price.getServiceCategory().getPart();
    OrderPart part = order.part(kind);
    if (part == null) {
      part = new OrderPart();
      part.setOrder(order);
      part.setKind(kind);
      order.getParts().add(part);
    }
    var line = new OrderItem();
    line.setOrder(order);
    line.setPart(part);
    line.setLineNumber(order.getItems().size() + 1);
    line.setServiceCategory(price.getServiceCategory());
    line.setClothingType(price.getClothingType());
    line.setQuantity(request.quantity());
    line.setUnitPrice(price.getPrice());
    line.setFinish(request.finish() == null ? Finish.fold : request.finish());
    line.setNotes(cleaned(request.notes()));
    order.getItems().add(line);
    return line;
  }

  private Stop addVisit(LaundryOrder order, StopKind kind, Address address, LocalDate day, int windowId) {
    var visit = new Stop();
    visit.setOrder(order);
    visit.setKind(kind);
    visit.setDay(day);
    visit.setWindow(slotService.window(day, windowId));
    visit.goTo(address);
    stopService.offerToUsualMan(visit);
    order.getStops().add(visit);
    return visit;
  }

  ServicePricing priceOf(OrderItemRequest item) {
    return servicePricingRepository.findToday(item.serviceCategoryId(), item.clothingTypeId())
        .orElseThrow(() -> new BadRequestException("This service is not offered for this cloth type. Please choose another one."));
  }

  private Address addressOf(User customer, UUID id) {
    Address address = addressRepository.findByIdAndUserId(id, customer.getId())
        .orElseThrow(() -> new NotFoundException("Address not found"));
    settingsService.servedArea(address.getArea().getId());
    return address;
  }

  private static String exactTimesOf(LaundryOrder order) {
    return exactTimeOf(order.visit(StopKind.pickup)) + " " + exactTimeOf(order.visit(StopKind.delivery));
  }

  private static String exactTimeOf(Stop visit) {
    return visit.getDay() + " " + visit.getWindow().getStartsAt() + "-" + visit.getWindow().getEndsAt();
  }

  private static String cleaned(String text) {
    return text == null || text.isBlank() ? null : text.trim();
  }
}
