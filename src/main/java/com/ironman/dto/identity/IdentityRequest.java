package com.ironman.dto.identity;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/** What is empty is shown as the system brings it. */
public record IdentityRequest(@Size(max = 60) String name, @Size(max = 60) String nameBn, @Size(max = 120) String tagline, @Size(max = 120) String taglineBn,
                              @Size(max = 200) String address, @Size(max = 200) String addressBn, @Size(max = 60) String city, @Size(max = 60) String cityBn,
                              @Pattern(regexp = "|#[0-9a-fA-F]{6}") String mainColor, @Pattern(regexp = "|#[0-9a-fA-F]{6}") String accentColor, UUID logoId,
                              @NotBlank @Size(max = 500) String reason) {}
