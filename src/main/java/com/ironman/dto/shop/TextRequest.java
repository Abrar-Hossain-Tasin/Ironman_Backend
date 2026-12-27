package com.ironman.dto.shop;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.Size;

/** A question to the customer, or a reason. */
public record TextRequest(@SaysWhy @Size(max = 300) String text) {}
