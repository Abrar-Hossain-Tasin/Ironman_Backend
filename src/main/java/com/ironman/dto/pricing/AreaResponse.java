package com.ironman.dto.pricing;

import com.ironman.model.Area;
import java.util.UUID;

public record AreaResponse(UUID id, String name, String nameBn) {
  public static AreaResponse from(Area area) {
    return new AreaResponse(area.getId(), area.getName(), area.getNameBn());
  }
}
