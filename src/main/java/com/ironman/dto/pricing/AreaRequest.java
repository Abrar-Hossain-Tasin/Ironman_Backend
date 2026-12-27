package com.ironman.dto.pricing;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * @param usualDeliveryManId gets new visits in this area first. Empty: the office gives them out
 * @param served             false: nobody can book from there
 */
public record AreaRequest(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 60) String nameBn, UUID usualDeliveryManId, boolean served,
                          int displayOrder, @SaysWhy @Size(max = 500) String reason) {}
