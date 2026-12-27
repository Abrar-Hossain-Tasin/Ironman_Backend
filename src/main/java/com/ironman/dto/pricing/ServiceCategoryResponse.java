package com.ironman.dto.pricing;

import com.ironman.model.PartKind;
import com.ironman.model.ServiceCategory;
import java.util.UUID;

/** @param sameDayHours so many hours after the pickup it can come back on the same day. Empty: never */
public record ServiceCategoryResponse(
    UUID id,
    String code,
    String name,
    String nameBn,
    String description,
    String descriptionBn,
    String icon,
    boolean needsCleaning,
    PartKind part,
    boolean needsIroning,
    int serviceDays,
    Integer sameDayHours,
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
        category.getDescriptionBn(),
        category.getIcon(),
        category.isNeedsCleaning(),
        category.getPart(),
        category.isNeedsIroning(),
        category.getServiceDays(),
        category.getSameDayHours(),
        category.getIconUrl(),
        category.getDisplayOrder()
    );
  }
}
