package com.ironman.dto.pricing;

import com.ironman.model.PartKind;
import com.ironman.model.ServiceCategory;
import java.util.UUID;

/** A service for the office, also one that is not offered any more. */
public record ServiceResponse(UUID id, String name, String nameBn, String description, String descriptionBn, String icon, PartKind part, boolean needsCleaning,
                              boolean needsIroning, int days, Integer sameDayHours, boolean offered, int displayOrder) {
  public static ServiceResponse from(ServiceCategory one) {
    return new ServiceResponse(one.getId(), one.getName(), one.getNameBn(), one.getDescription(), one.getDescriptionBn(), one.getIcon(), one.getPart(),
        one.isNeedsCleaning(), one.isNeedsIroning(), one.getServiceDays(), one.getSameDayHours(), one.isActive(), one.getDisplayOrder());
  }
}
