package com.ironman.dto.delivery;

import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.order.StopResponse;
import com.ironman.dto.payment.Money;
import com.ironman.dto.pricing.SameDayPrice;
import com.ironman.model.DiscountType;
import com.ironman.model.Finish;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderStatus;
import com.ironman.model.PaymentMethod;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * Everything that a delivery man needs at one door.
 *
 * @param canBegin false: the parcel is still in the shop
 * @param notes    what the office promised
 * @param numbers  for the new total while he counts
 * @param due      what he has to take for the parcel
 * @param payLater the owner lets the customer pay later
 * @param payLaterAsked the question to the owner and the answer, so that nobody asks twice
 * @param sameDay  the clothes shall come back on the day of the pickup
 * @param waitMinutes so long he waits if nobody opens
 * @param missedBefore why the last trip to this door did not work out. Empty: it is the first one
 * @param cash     what he took in cash with this parcel. Empty before
 * @param lessPaid why less was paid than was due, if his phone could not know it at the door
 */
public record DoorStopResponse(
    StopResponse stop,
    UUID orderId,
    String orderNumber,
    OrderStatus orderStatus,
    String bagNumber,
    int pieces,
    boolean canBegin,
    List<Line> lines,
    String specialInstructions,
    List<String> notes,
    PaymentMethod paymentMethod,
    BigDecimal total,
    Numbers numbers,
    BigDecimal paid,
    BigDecimal due,
    BigDecimal cash,
    boolean payLater,
    OrderResponse.PayLaterAsked payLaterAsked,
    boolean sameDay,
    int waitMinutes,
    StopState missedBefore,
    String lessPaid
) {
  /** @param counted empty before the pickup */
  public record Line(UUID itemId, String clothing, String service, int quantity, Integer counted, BigDecimal unitPrice, Finish finish,
                     String notes) {}

  /** What PriceRule works with. Without another count, the work and the discount are the ones of the booking. @param sameDay empty: this order pays nothing extra for it */
  public record Numbers(BigDecimal deliveryCharge, BigDecimal freeDeliveryFrom, SameDayPrice sameDay, BigDecimal extraTrips, BigDecimal credit,
                        BigDecimal services, BigDecimal discount, Coupon coupon) {}

  public record Coupon(DiscountType discountType, BigDecimal discountValue, BigDecimal minOrderAmount, BigDecimal maxDiscountAmount) {
    public static Coupon from(com.ironman.model.Coupon coupon) {
      return new Coupon(coupon.getDiscountType(), coupon.getDiscountValue(), coupon.getMinOrderAmount(), coupon.getMaxDiscountAmount());
    }
  }

  public static DoorStopResponse from(Stop stop, List<String> notes, Coupon coupon, Money money, BigDecimal cash) {
    LaundryOrder order = stop.getOrder();
    return new DoorStopResponse(
        StopResponse.from(stop, true),
        order.getId(),
        order.getOrderNumber(),
        order.getStatus(),
        order.getBagNumber(),
        stop.getKind() == StopKind.pickup ? order.pieceCount() : order.piecesOf(stop).size(),
        stop.getKind() == StopKind.pickup || order.hasLeftWith(stop),
        order.itemsInUse().stream()
            .map(item -> new Line(item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(),
                item.getQuantity(), order.countedAtTheDoor(item), item.getUnitPrice(), item.getFinish(), item.getNotes()))
            .toList(),
        order.getSpecialInstructions(),
        notes,
        order.getPaymentMethod(),
        order.getTotalAmount(),
        new Numbers(order.getSettings().deliveryChargeNow(), order.getSettings().getFreeDeliveryFrom(),
            order.paysForSameDay() ? SameDayPrice.from(order.getSettings()) : null, order.getExtraTripCharge(),
            order.creditsTogether(), order.getServicesTotal(), order.getDiscountAmount(), coupon),
        money.paid(),
        money.dueNow().max(BigDecimal.ZERO),
        cash,
        order.isPayLater(),
        OrderResponse.PayLaterAsked.from(order),
        order.sameDayIsOpen(),
        order.getSettings().getDoorWaitMinutes(),
        order.missedBefore(stop),
        stop.getLessPaidReason()
    );
  }
}
