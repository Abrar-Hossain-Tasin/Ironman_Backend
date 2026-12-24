package com.ironman.dto.order;

import com.ironman.config.Right;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
import com.ironman.model.PaymentMethod;
import com.ironman.model.StopKind;
import com.ironman.model.UserRole;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * An order as one role may see it.
 *
 * @param pickup      the newest visit of its kind, the missed ones are left out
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
    LocalDate promisedDay,
    int serviceDays,
    String specialInstructions,
    String bagNumber,
    PaymentMethod paymentMethod,
    BigDecimal servicesTotal,
    BigDecimal deliveryCharge,
    BigDecimal extraTripCharge,
    BigDecimal discountAmount,
    String couponCode,
    BigDecimal creditAmount,
    BigDecimal totalAmount,
    List<OrderItemResponse> items,
    boolean canMovePickup,
    boolean canMoveDelivery,
    boolean canCancel,
    String cancelReason,
    Instant createdAt,
    Instant updatedAt
) {
  public record Part(UUID id, PartKind kind, PartStep step, Instant since) {
    static Part from(OrderPart part) {
      return new Part(part.getId(), part.getKind(), part.getStep(), part.getStepSince());
    }
  }

  public static OrderResponse from(LaundryOrder order, UserRole viewer) {
    boolean withPlace = Right.SEE_ADDRESS.allows(viewer);
    return new OrderResponse(
        order.getId(),
        order.getOrderNumber(),
        UserSummary.from(order.getCustomer()),
        order.getStatus(),
        order.getParts().stream().map(Part::from).toList(),
        StopResponse.from(order.visit(StopKind.pickup), withPlace),
        StopResponse.from(order.visit(StopKind.delivery), withPlace),
        order.getPromisedDay(),
        order.serviceDays(),
        order.getSpecialInstructions(),
        order.getBagNumber(),
        order.getPaymentMethod(),
        order.getServicesTotal(),
        order.getDeliveryCharge(),
        order.getExtraTripCharge(),
        order.getDiscountAmount(),
        order.getCouponCode(),
        order.getCreditAmount(),
        order.getTotalAmount(),
        order.getItems().stream().map(OrderItemResponse::from).toList(),
        order.canMove(StopKind.pickup),
        order.canMove(StopKind.delivery),
        order.canCancel(),
        order.getCancelReason(),
        order.getCreatedAt(),
        order.getUpdatedAt()
    );
  }
}
