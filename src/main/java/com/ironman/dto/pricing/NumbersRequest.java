package com.ironman.dto.pricing;

import com.ironman.model.PhoneOrderCopy;
import com.ironman.config.SaysWhy;
import com.ironman.config.WholeTaka;
import com.ironman.model.BkashKind;
import com.ironman.model.DiscountType;
import jakarta.validation.constraints.DecimalMax;
import jakarta.validation.constraints.DecimalMin;
import jakarta.validation.constraints.Digits;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;

/**
 * The accounts admin changes the prices, the change and the same day. All others are for the owner, see SettingsService.
 *
 * @param claimHours like the next four empty: as before
 */
public record NumbersRequest(
    @NotNull Boolean deliveryChargeOn,
    @NotNull @DecimalMin("0") @DecimalMax("10000") @WholeTaka @Digits(integer = 5, fraction = 2) BigDecimal deliveryCharge,
    @NotNull @DecimalMin("0") @DecimalMax("100000") @WholeTaka @Digits(integer = 6, fraction = 2) BigDecimal freeDeliveryFrom,
    @NotNull @DecimalMin("0") @DecimalMax("10000") @WholeTaka @Digits(integer = 5, fraction = 2) BigDecimal extraTripCharge,
    @NotNull Boolean sameDayOn,
    @NotNull DiscountType sameDayType,
    @NotNull @DecimalMin("0") @DecimalMax("10000") @WholeTaka @Digits(integer = 5, fraction = 2) BigDecimal sameDayValue,
    @NotNull @DecimalMin("0") @DecimalMax("100000") @Digits(integer = 6, fraction = 2) BigDecimal changeAmount,
    @NotNull @DecimalMin("0") @DecimalMax("100000") @Digits(integer = 6, fraction = 2) BigDecimal creditLimit,
    @Min(1) @Max(1000) int creditDays,
    @Min(1) @Max(100) int lossFactor,
    @Min(1) @Max(720) Integer claimHours,
    @Min(1) @Max(720) Integer answerHours,
    @Min(1) @Max(720) Integer searchHours,
    @Min(1) @Max(60) Integer doorWaitMinutes,
    @Min(1) @Max(60) Integer refundDays,
    @Size(max = 20) String bkashNumber,
    BkashKind bkashKind,
    @Size(max = 20) String shopPhone,
    @Email @Size(max = 200) String shopEmail,
    PhoneOrderCopy phoneOrderCopy,
    @NotNull Boolean payCutsAllowed,
    @SaysWhy @Size(max = 500) String reason) {}
