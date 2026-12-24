package com.ironman.dto.order;

import com.ironman.model.Finish;
import com.ironman.model.OrderItem;
import com.ironman.model.PartKind;
import java.math.BigDecimal;
import java.util.UUID;

/** @param counted at the door. Empty before the pickup */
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
    BigDecimal unitPrice,
    BigDecimal subtotal,
    Finish finish,
    String notes
) {
  public static OrderItemResponse from(OrderItem item) {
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
        item.getUnitPrice(),
        item.getUnitPrice().multiply(BigDecimal.valueOf(item.getOrder().getPickedUpAt() == null ? item.getQuantity() : item.getOrder().countedAtTheDoor(item))),
        item.getFinish(),
        item.getNotes()
    );
  }
}
