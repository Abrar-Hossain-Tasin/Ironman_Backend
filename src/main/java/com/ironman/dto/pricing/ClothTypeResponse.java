package com.ironman.dto.pricing;

import com.ironman.model.ClothingType;
import java.util.UUID;

/** For the office, with the ones that are not offered any more. */
public record ClothTypeResponse(UUID id, String name, String nameBn, boolean alwaysPhoto, boolean offered, int displayOrder) {
  public static ClothTypeResponse from(ClothingType type) {
    return new ClothTypeResponse(type.getId(), type.getName(), type.getNameBn(), type.isAlwaysPhoto(), type.isActive(), type.getDisplayOrder());
  }
}
