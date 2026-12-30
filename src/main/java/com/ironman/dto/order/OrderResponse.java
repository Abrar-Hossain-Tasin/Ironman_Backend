package com.ironman.dto.order;

import com.ironman.config.Right;
import com.ironman.dto.payment.Money;
import com.ironman.dto.shop.PieceNoteResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.AgreedHow;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
import com.ironman.model.PaymentMethod;
import com.ironman.model.Piece;
import com.ironman.model.PieceCount;
import com.ironman.model.PieceMark;
import com.ironman.model.SameDayResult;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.service.PriceRule.Bill;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/**
 * An order as one role may see it.
 *
 * @param pickup      the newest visit of its kind. The ones before it are in missedVisits
 * @param count       what both sides agreed on at the door
 * @param waitingPieces too much in the bag, and the office has to ask
 * @param pieceNotes  photos, stains and questions, only of the pieces that have any
 * @param canComeInTwo the finished pieces can come first
 * @param restNeedsTime the pieces that followed are packed, and nobody has chosen yet when they come
 * @param payLater    why the owner allows it. Only for the office
 * @param sameDay     booked to come back on the day of the pickup. Empty: a normal order
 * @param stopped     cancelled after the pickup: what is finished and what it costs
 * @param reportUntil until then the customer can report something. Empty: nothing is back yet
 * @param parcelWith  who has it, while it is out
 * @param withWhoLeft who has the clothes now and does not work here any more. Only for the office. Empty: nobody
 * @param nextPickupCost and the next one: what one more trip costs, after the missed ones
 * @param serviceDays so many days lie between pickup and return at least
 * @param canMovePickup and the next two: decided here once, so that no page offers what the backend would refuse
 */
public record OrderResponse(
    UUID id,
    String orderNumber,
    UserSummary customer,
    OrderStatus status,
    List<Part> parts,
    StopResponse pickup,
    StopResponse delivery,
    List<StopResponse> missedVisits,
    Count count,
    Count shopCount,
    int waitingPieces,
    List<Missing> missingPieces,
    List<PieceNoteResponse> pieceNotes,
    boolean canComeInTwo,
    boolean restNeedsTime,
    LocalDate promisedDay,
    int serviceDays,
    String specialInstructions,
    String bagNumber,
    Integer bagCount,
    int pieces,
    PaymentMethod paymentMethod,
    BigDecimal servicesTotal,
    BigDecimal deliveryCharge,
    BigDecimal extraTripCharge,
    SameDay sameDay,
    BigDecimal discountAmount,
    String couponCode,
    BigDecimal creditAmount,
    BigDecimal totalAmount,
    Money money,
    String payLater,
    PayLaterAsked payLaterAsked,
    StoppedResponse stopped,
    Instant reportUntil,
    String parcelWith,
    String withWhoLeft,
    List<OrderItemResponse> items,
    boolean canMovePickup,
    boolean canMoveDelivery,
    boolean canCancel,
    BigDecimal nextPickupCost,
    BigDecimal nextDeliveryCost,
    String cancelReason,
    Instant createdAt,
    Instant updatedAt
) {
  /**
   * @param charge a part of the total. 0 after it went off
   * @param hours  so many lie between the pickup and the return. Empty: today one of its services is never done on the same day
   * @param result empty: the promise is open
   */
  public record SameDay(BigDecimal charge, Integer hours, SameDayResult result) {
    static SameDay from(LaundryOrder order) {
      return !order.isSameDay() ? null : new SameDay(order.getSameDayCharge(), order.sameDayHours().orElse(null), order.getSameDayResult());
    }
  }

  /** @param answer empty: the owner has not answered yet */
  public record PayLaterAsked(String question, String by, Instant at, Boolean answer) {
    public static PayLaterAsked from(LaundryOrder order) {
      return order.getPayLaterAskedAt() == null ? null
          : new PayLaterAsked(order.getPayLaterQuestion(), order.getPayLaterAskedBy().getFullName(), order.getPayLaterAskedAt(), order.getPayLaterAllowed());
    }
  }

  public record Part(UUID id, PartKind kind, PartStep step, Instant since) {
    static Part from(OrderPart part) {
      return new Part(part.getId(), part.getKind(), part.getStep(), part.getStepSince());
    }
  }

  /** Both names, and how the customer said yes. */
  public record Count(String countedBy, String agreedName, AgreedHow agreedHow, String slipNumber, Instant at) {
    static Count from(PieceCount count) {
      return count == null ? null
          : new Count(count.getCountedBy().getFullName(), count.getAgreedName(), count.getAgreedHow(), count.getSlipNumber(), count.getCountedAt());
    }
  }

  /**
   * A piece that nobody finds. The search goes on, and the rest of the order too.
   *
   * @param until      then it counts as lost, and the shop pays without a report
   * @param lastPerson only for the office
   */
  public record Missing(String clothing, String service, Instant since, Instant until, String lastPlace, String lastPerson) {
    static Missing from(Piece piece, boolean withName) {
      return new Missing(piece.getItem().getClothingType().getName(), piece.getItem().getServiceCategory().getName(), piece.getMissingSince(),
          piece.getMissingSince().plus(Duration.ofHours(piece.getOrder().getSettings().getSearchHours())),
          piece.getLastPlace(), withName && piece.getLastPerson() != null ? piece.getLastPerson().getFullName() : null);
    }
  }

  /**
   * @param viewer        what the reader may do
   * @param costIfStopped only for an order that the customer cancels after the pickup
   */
  public static OrderResponse from(LaundryOrder order, Set<Right> viewer, Money money, Bill costIfStopped) {
    boolean withPlace = viewer.contains(Right.SEE_ADDRESS);
    boolean forOffice = viewer.contains(Right.SEE_ALL_ORDERS);
    return new OrderResponse(
        order.getId(),
        order.getOrderNumber(),
        UserSummary.from(order.getCustomer()),
        order.getStatus(),
        order.getParts().stream().map(Part::from).toList(),
        StopResponse.from(order.visit(StopKind.pickup), withPlace, forOffice),
        StopResponse.from(order.visit(StopKind.delivery), withPlace, forOffice),
        order.getStops().stream().filter(stop -> StopState.MISSED.contains(stop.getState())).map(stop -> StopResponse.from(stop, withPlace)).toList(),
        Count.from(order.doorCount()),
        Count.from(order.shopCount()),
        (int) order.getPieces().stream().filter(Piece::isTooMuch).count(),
        order.getPieces().stream().filter(piece -> piece.getMark() == PieceMark.missing)
            .map(piece -> Missing.from(piece, forOffice)).toList(),
        order.getPieces().stream().filter(piece -> !PieceMark.NEVER_HERE.contains(piece.getMark()))
            .sorted(Comparator.comparing(Piece::getTagNumber, Comparator.nullsLast(Comparator.naturalOrder())))
            .map(piece -> PieceNoteResponse.from(piece, forOffice)).filter(PieceNoteResponse::saysSomething).toList(),
        order.canComeInTwo(forOffice),
        order.restNeedsTime(),
        order.getPromisedDay(),
        order.serviceDays(),
        order.getSpecialInstructions(),
        order.getBagNumber(),
        order.getBagCount(),
        order.pieceCount(),
        order.getPaymentMethod(),
        order.getServicesTotal(),
        order.getDeliveryCharge(),
        order.getExtraTripCharge(),
        SameDay.from(order),
        order.getDiscountAmount(),
        order.getCouponCode(),
        order.getCreditAmount(),
        order.getTotalAmount(),
        money,
        forOffice && order.isPayLater() ? order.getPayLaterReason() : null,
        viewer.contains(Right.BOOK) ? null : PayLaterAsked.from(order),
        StoppedResponse.from(order, costIfStopped),
        order.canBeReportedUntil(),
        order.parcelIsWith().map(User::getFullName).orElse(null),
        forOffice ? order.isOutsideWith().filter(man -> !man.isActive()).map(User::getFullName).orElse(null) : null,
        order.itemsInUse().stream().map(OrderItemResponse::from).toList(),
        order.canMove(StopKind.pickup),
        order.canMove(StopKind.delivery),
        order.canCancel(),
        order.nextTripCost(StopKind.pickup),
        order.nextTripCost(StopKind.delivery),
        order.getCancelReason(),
        order.getCreatedAt(),
        order.getUpdatedAt()
    );
  }
}
