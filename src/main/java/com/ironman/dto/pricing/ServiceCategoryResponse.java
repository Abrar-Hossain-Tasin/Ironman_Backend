package com.ironman.dto.pricing;

import com.ironman.model.PartKind;
import com.ironman.model.ServiceCategory;
import java.util.UUID;

public record ServiceCategoryResponse(
    UUID id,
    String code,
    String name,
    String nameBn,
    String description,
    PartKind part,
    boolean needsIroning,
    int serviceDays,
    String iconUrl,
    int displayOrder
) {
  public static ServiceCategoryResponse from(ServiceCategory category) {
    return new ServiceCategoryResponse(
        category.getId(),
        category.getCode(),
        category.getName(),
        category.getNameBn(),
        category.getDescription(),
        category.getPart(),
        category.isNeedsIroning(),
        category.getServiceDays(),
        category.getIconUrl(),
        category.getDisplayOrder()
    );
  }
}
