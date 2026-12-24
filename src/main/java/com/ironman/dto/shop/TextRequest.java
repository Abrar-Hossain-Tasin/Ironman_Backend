package com.ironman.dto.shop;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** A question to the customer, or a reason. */
public record TextRequest(@NotBlank @Size(max = 300) String text) {}
