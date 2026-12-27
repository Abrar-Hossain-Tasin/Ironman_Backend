package com.ironman.dto.pricing;

import com.ironman.config.SaysWhy;
import com.ironman.model.PartKind;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * A service of the price list.
 *
 * @param part         like the next four only for a new one. It decides which steps the clothes go through in the shop
 * @param sameDayHours so many hours after the pickup it can come back on the same day. 0 or empty: never
 */
public record ServiceRequest(@NotBlank @Size(max = 60) String name, @NotBlank @Size(max = 60) String nameBn, @Size(max = 200) String description,
                             @Size(max = 200) String descriptionBn,
                             @NotNull @Pattern(regexp = "wash|wash_iron|iron|dry_clean|steam|home|shoe|bag|star") String icon, PartKind part, boolean needsCleaning,
                             boolean needsIroning, @Min(1) @Max(30) Integer days, @Min(0) @Max(8) Integer sameDayHours, boolean offered,
                             @Min(0) @Max(1000) int displayOrder, @SaysWhy @Size(max = 500) String reason) {}
