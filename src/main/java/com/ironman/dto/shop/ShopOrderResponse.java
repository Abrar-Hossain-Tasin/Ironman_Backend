package com.ironman.dto.shop;

import com.ironman.model.Finish;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
import com.ironman.model.PieceMark;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * An order as the shop floor sees it: what has to be done, and by when. No customer, no address and no price.
 *
 * @param dueDay the parcel leaves on this day, not before {@code dueTime}
 * @param late   it should have been packed by now
 */
public record ShopOrderResponse(
    UUID orderId,
    String orderNumber,
    OrderStatus status,
    String bagNumber,
    int bagCount,
    LocalDate dueDay,
    LocalTime dueTime,
    boolean late,
    String specialInstructions,
    List<Part> parts
) {
  /**
   * @param next    the step that comes now. Empty at the end, and while somebody has to ask the customer
   * @param before  for a tap that was wrong
   * @param waiting there is a piece that needs the customer's yes
   */
  public record Part(UUID id, PartKind kind, PartStep step, Instant since, PartStep next, PartStep before, boolean waiting, UUID ironerId,
                     String ironer, List<Line> lines) {
    static Part from(OrderPart part) {
      boolean waiting = part.isWaitingForTheCustomer();
      return new Part(part.getId(), part.getKind(), part.getStep(), part.getStepSince(), waiting ? null : part.nextStep(), part.stepBefore(),
          waiting, part.getIroner() == null ? null : part.getIroner().getId(), part.getIroner() == null ? null : part.getIroner().getFullName(),
          part.getOrder().getItems().stream().filter(item -> item.getPart().getId().equals(part.getId())).map(Line::from).filter(line -> !line.pieces().isEmpty()).toList());
    }
  }

  public record Line(UUID itemId, String clothing, String service, Finish finish, String notes, List<Piece> pieces) {
    static Line from(OrderItem item) {
      return new Line(item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(), item.getFinish(), item.getNotes(),
          item.getOrder().getPieces().stream()
              .filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark()))
              .sorted(Comparator.comparing(com.ironman.model.Piece::getCreatedAt).thenComparing(com.ironman.model.Piece::getId))
              .map(piece -> new Piece(piece.getId(), piece.getMark(), piece.isExtra(), piece.getArrivedAt() != null, piece.getAcceptedAt() != null))
              .toList());
    }
  }

  /** @param arrived it lies in front of the packer */
  public record Piece(UUID id, PieceMark mark, boolean extra, boolean arrived, boolean packed) {}

  public static ShopOrderResponse from(LaundryOrder order) {
    Stop back = order.visit(StopKind.delivery);
    return new ShopOrderResponse(order.getId(), order.getOrderNumber(), order.getStatus(), order.getBagNumber(), order.getBagCount(),
        back.getDay(), back.getWindow().getStartsAt(), order.serviceIsNotFinished() && Instant.now().isAfter(order.dueAt()),
        order.getSpecialInstructions(), order.getParts().stream().map(Part::from).filter(part -> !part.lines().isEmpty()).toList());
  }
}
