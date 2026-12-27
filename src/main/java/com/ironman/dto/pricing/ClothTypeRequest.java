package com.ironman.dto.pricing;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * @param alwaysPhoto photographed before any work, like a saree
 * @param offered     false: nobody can book it any more
 */
public record ClothTypeRequest(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 60) String nameBn, boolean alwaysPhoto, boolean offered,
                               int displayOrder, @SaysWhy @Size(max = 500) String reason) {}
