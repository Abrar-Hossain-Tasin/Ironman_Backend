package com.ironman.dto.pricing;

import com.ironman.model.ServiceCategory;
import java.util.UUID;

public record ServiceCategoryResponse(
    UUID id,
    String code,
    String name,
    String nameBn,
    String description,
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
        category.getIconUrl(),
        category.getDisplayOrder()
    );
  }
}
