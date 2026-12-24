package com.ironman.dto.shop;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * @param ironerId who really ironed it. Empty: this was right
 * @param atFault  only for a piece that was sent back. Empty: this was right
 */
public record CorrectCheckRequest(UUID ironerId, Boolean atFault, @NotBlank @Size(max = 300) String reason) {}
