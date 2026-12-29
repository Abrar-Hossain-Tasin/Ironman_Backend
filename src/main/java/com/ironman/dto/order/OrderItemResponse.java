package com.ironman.dto.order;

import com.ironman.model.Finish;
import com.ironman.model.OrderItem;
import com.ironman.model.PartKind;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

/**
 * @param counted at the door. Empty before the pickup
 * @param inShop  so many of them are here. Empty before the bag is opened
 * @param lessPieces so many of the pieces cost less than the price, or nothing, for example because the shop pays for one. Empty before the pickup
 * @param lessReason why, if it is the same for all of them
 */
public record OrderItemResponse(
    UUID id,
    int lineNumber,
    PartKind part,
    UUID clothingTypeId,
    String clothingTypeName,
    UUID serviceCategoryId,
    String serviceCategoryName,
    int quantity,
    Integer counted,
    Integer inShop,
    Integer pieces,
    BigDecimal unitPrice,
    BigDecimal subtotal,
    Finish finish,
    String notes,
    Integer lessPieces,
    String lessReason
) {
  /** What all of them would cost. Less what stands in lessPieces, it is the subtotal. */
  public BigDecimal fullPrice() {
    return unitPrice.multiply(BigDecimal.valueOf(pieces == null ? quantity : pieces));
  }

  public static OrderItemResponse from(OrderItem item) {
    boolean isBooked = item.getOrder().getPickedUpAt() == null;
    List<Piece> cheaper = isBooked ? List.of() : item.getOrder().getPieces().stream()
        .filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark()) && piece.getPrice().compareTo(item.getUnitPrice()) < 0).toList();
    List<String> reasons = cheaper.stream().map(Piece::getPriceReason).distinct().toList();
    return new OrderItemResponse(
        item.getId(),
        item.getLineNumber(),
        item.getPart().getKind(),
        item.getClothingType().getId(),
        item.getClothingType().getName(),
        item.getServiceCategory().getId(),
        item.getServiceCategory().getName(),
        item.getQuantity(),
        item.getOrder().countedAtTheDoor(item),
        item.getOrder().shopCount() == null ? null : (int) item.getOrder().getPieces().stream().filter(piece -> piece.isOf(item) && piece.isHere()).count(),
        isBooked ? null : (int) item.getOrder().getPieces().stream()
            .filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark())).count(),
        item.getUnitPrice(),
        isBooked ? item.getUnitPrice().multiply(BigDecimal.valueOf(item.getQuantity())) : item.getOrder().getPieces().stream()
            .filter(piece -> piece.isOf(item)).map(Piece::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add),
        item.getFinish(),
        item.getNotes(),
        isBooked ? null : cheaper.size(),
        reasons.size() == 1 ? reasons.get(0) : null
    );
  }
}
