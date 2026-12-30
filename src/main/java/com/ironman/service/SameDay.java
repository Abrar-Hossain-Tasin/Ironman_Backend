package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.ShopTime;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.model.SameDayResult;
import com.ironman.model.ServiceCategory;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Clothes that come back on the day of the pickup, for a higher price. The promise is open until they are back.
 * If they come later because of the shop, the extra price goes off the bill by itself.
 */
@Component
@RequiredArgsConstructor
public class SameDay {
  private final SettingsService settingsService;
  private final PieceBill pieceBill;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  /** The return as it was planned, before somebody moves it. */
  record Plan(LocalDate day, Instant end, StopState state, boolean shopAtFault) {
    static Plan of(Stop visit) {
      return new Plan(visit.getDay(), ShopTime.at(visit.getDay(), visit.getWindow().getEndsAt()), visit.getState(), visit.isShopAtFault());
    }
  }

  /**
   * Before the pickup both visits have to fit together: on the day of the pickup the work needs its hours, on a later one its days.
   *
   * @param offered whether this order may come back on the day of its pickup at all
   * @return true: it does
   */
  boolean fits(LaundryOrder order, boolean offered) {
    return fits(order, offered, order.itemsInUse().stream().map(item -> item.getServiceCategory()).toList());
  }

  /** @param services all that shall be done, also what is not in the order yet */
  boolean fits(LaundryOrder order, boolean offered, List<ServiceCategory> services) {
    Stop pickup = order.visit(StopKind.pickup);
    Stop back = order.visit(StopKind.delivery);
    int days = services.stream().mapToInt(ServiceCategory::getServiceDays).max().orElse(0);
    LocalDate earliest = pickup.getDay().plusDays(days);
    if (!back.getDay().isBefore(earliest)) {
      return false;
    }
    if (!offered || !back.getDay().equals(pickup.getDay())) {
      throw new BadRequestException("The work needs " + days + (days == 1 ? " day" : " days") + ". Please choose a return day from " + earliest + " on.");
    }
    List<String> never = services.stream().filter(service -> service.getSameDayHours() == null)
        .map(ServiceCategory::getName).distinct().toList();
    if (!never.isEmpty()) {
      throw new BadRequestException(never.get(0) + " never comes back on the same day. Please choose a return day from " + earliest + " on.");
    }
    int hours = services.stream().mapToInt(ServiceCategory::getSameDayHours).max().orElseThrow();
    if (hoursBetween(pickup, back) < hours) {
      throw new BadRequestException("The work needs " + hours + (hours == 1 ? " hour" : " hours") + " after the pickup. Please choose a later time for the return.");
    }
    return true;
  }

  /** The delivery man adds something at the door. Whether it can be done until the return that is planned. */
  void canBeAdded(LaundryOrder order, ServiceCategory service) {
    Stop back = order.visit(StopKind.delivery);
    int days = service.getServiceDays();
    if (!back.getDay().isBefore(ShopTime.today().plusDays(days))) {
      return;
    }
    Integer hours = order.sameDayIsOpen() ? service.getSameDayHours() : null;
    if (hours == null || hoursBetween(order.visit(StopKind.pickup), back) < hours) {
      throw new BadRequestException(service.getName() + " needs " + (hours == null ? days + " days" : hours + " hours")
          + ", and the return is planned earlier. Please call the shop.");
    }
  }

  /**
   * Before the pickup somebody has chosen other times. With a later return day it becomes a normal order, and the extra price goes off.
   * A normal order never becomes a dearer one by that: it has to be booked new.
   *
   * @param before the return as it was
   * @return what the customer has to know about the price. Empty: nothing
   */
  String movedBeforeThePickup(LaundryOrder order, Plan before) {
    boolean asBefore = order.visit(StopKind.delivery).getDay().equals(before.day());
    if (fits(order, order.isSameDay() && (asBefore || settingsService.numbers().isSameDayOn())) || !order.isSameDay()) {
      return "";
    }
    BigDecimal extra = order.getSameDayCharge();
    order.setSameDay(false);
    pieceBill.write(order, PriceRule.less(order, order.getServicesTotal()), "It does not come back on the day of the pickup any more");
    return isOff(order, extra);
  }

  /**
   * After the pickup the return gets another day.
   *
   * @param before        the return as it was
   * @param customersWish nobody in the shop needs the later day
   * @return what the customer has to know about the price. Empty: nothing
   */
  String movedAfterThePickup(LaundryOrder order, Plan before, boolean customersWish) {
    if (!order.sameDayIsOpen() || !order.visit(StopKind.delivery).getDay().isAfter(before.day())) {
      return "";
    }
    boolean wasThere = StopState.MISSED.contains(before.state()) && !before.shopAtFault();
    boolean stillInTime = StopState.NOT_FINISHED.contains(before.state()) && !Instant.now().isAfter(before.end());
    if (wasThere || customersWish && stillInTime) {
      order.setSameDayResult(SameDayResult.stays);
      historyService.orderChanged(order.getId(), "order", order.getId(), "same_day", null, "stays", "The customer wanted a later day");
      return order.getSameDayCharge().signum() == 0 ? "" : "\nThe extra price for the same day stays, because you wanted a later day.";
    }
    BigDecimal extra = order.getSameDayCharge();
    order.setSameDayResult(SameDayResult.off);
    pieceBill.write(order, PriceRule.less(order, order.getServicesTotal()), "It does not come back on the day of the pickup");
    historyService.orderChanged(order.getId(), "order", order.getId(), "same_day", MoneyService.text(extra), "off", "The return was moved because of the shop");
    return isOff(order, extra);
  }

  /** The customer has cancelled and said yes to the cost. What is finished was done for the same day. */
  void cancelledAfterThePickup(LaundryOrder order) {
    if (order.sameDayIsOpen() && !Instant.now().isAfter(Plan.of(order.visit(StopKind.delivery)).end())) {
      order.setSameDayResult(SameDayResult.stays);
    }
  }

  /**
   * The day is over. Everything is back, or the customer was not there: the extra price stays. Else it goes off.
   * If even one piece is missing, the promise was not kept.
   */
  @Transactional(propagation = Propagation.MANDATORY)
  public void dayIsOver(LaundryOrder order) {
    List<Stop> returns = order.getStops().stream().filter(stop -> stop.getKind() == StopKind.delivery).toList();
    LocalDate day = returns.stream().filter(stop -> stop.getTripNumber() == 1).findFirst().orElseThrow().getDay();
    boolean isBack = order.getPieces().stream().filter(piece -> !PieceMark.NEVER_HERE.contains(piece.getMark())).allMatch(piece -> cameBackBy(day, piece));
    boolean nobodyTookIt = returns.stream()
        .anyMatch(stop -> stop.getDay().equals(day) && StopState.MISSED.contains(stop.getState()) && !stop.isShopAtFault());
    if (isBack || nobodyTookIt) {
      order.setSameDayResult(SameDayResult.stays);
      return;
    }
    BigDecimal extra = order.getSameDayCharge();
    order.setSameDayResult(SameDayResult.off);
    String why = "It did not come back on the day of the pickup";
    BigDecimal tooMuch = pieceBill.write(order, PriceRule.less(order, order.getServicesTotal()), why);
    historyService.changedByItself(order.getId(), "order", order.getId(), "same_day", MoneyService.text(extra), "off", why);
    if (extra.signum() == 0) {
      return;
    }
    notificationService.notifyUser(order.getCustomer(), MessageKind.payment, order, null, "The extra price is off: " + order.getOrderNumber(),
        "Your clothes did not come back on the day of the pickup. That was our fault, so you do not pay the " + MoneyService.text(extra) + " for it. The total is now "
            + MoneyService.text(order.getTotalAmount()) + "." + (tooMuch.signum() > 0 ? " You get " + MoneyService.text(tooMuch) + " back." : ""));
    notificationService.notifyAdmins(MessageKind.payment, order, null, "Not back on the same day: " + order.getOrderNumber(),
        "The extra price of " + MoneyService.text(extra) + " is off.");
  }

  private static boolean cameBackBy(LocalDate day, Piece piece) {
    Stop visit = piece.getDeliveryStop();
    return visit != null && visit.getState() == StopState.done && !ShopTime.dayOf(visit.getFinishedAt()).isAfter(day);
  }

  private static String isOff(LaundryOrder order, BigDecimal extra) {
    return extra.signum() == 0 ? "" : "\nYour clothes do not come back on the day of the pickup, so the extra price of " + MoneyService.text(extra)
        + " is off. The total is now " + MoneyService.text(order.getTotalAmount()) + ".";
  }

  /** Between the end of the pickup and the begin of the return, on one day. */
  private static double hoursBetween(Stop pickup, Stop back) {
    return Duration.between(pickup.getWindow().getEndsAt(), back.getWindow().getStartsAt()).toMinutes() / 60.0;
  }
}
