package com.ironman.dto.user;

import com.ironman.model.ContactWay;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

public record AddressRequest(
    @NotBlank @Size(max = 40) String label,
    @NotBlank @Size(max = 200) String addressLine1,
    @Size(max = 200) String addressLine2,
    @NotNull UUID areaId,
    @NotBlank String city,
    @Pattern(regexp = "[0-9]{4}", message = "A postal code has 4 digits.") String postalCode,
    BigDecimal latitude,
    BigDecimal longitude,
    ContactWay contactWay,
    @Size(max = 10) List<@NotBlank @Size(max = 80) String> people,
    boolean defaultAddress
) {}
