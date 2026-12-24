package com.ironman.dto.shop;

import com.ironman.model.PartStep;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * @param to            cleaning or ironing
 * @param ironerAtFault only for a piece that somebody has ironed. No: this ironing is paid all the same
 * @param ironerId      who irons it again. Empty: the same one
 */
public record SendBackRequest(@NotNull PartStep to, @NotBlank @Size(max = 300) String reason, Boolean ironerAtFault, UUID ironerId) {}
