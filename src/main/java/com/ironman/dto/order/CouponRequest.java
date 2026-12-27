package com.ironman.dto.order;

import com.ironman.model.DiscountType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.time.Instant;

/** @param reason for the history. A change needs one, a new coupon can have one */
public record CouponRequest(
    @NotBlank String code,
    @Size(max = 300) String description,
    @Size(max = 300) String descriptionBn,
    @NotNull DiscountType discountType,
    @NotNull @Positive @DecimalMax("100000") BigDecimal discountValue,
    @PositiveOrZero @DecimalMax("1000000") BigDecimal minOrderAmount,
    @Positive @DecimalMax("100000") BigDecimal maxDiscountAmount,
    Instant validFrom,
    Instant validTo,
    Integer maxUses,
    Integer maxUsesPerUser,
    Boolean active,
    @Size(max = 500) String reason
) {}
