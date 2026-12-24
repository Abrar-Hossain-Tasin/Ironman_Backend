package com.ironman.dto.shop;

import jakarta.validation.constraints.NotNull;
import java.util.Set;
import java.util.UUID;

/**
 * What lies in front of the packer.
 *
 * @param arrived the pieces that are there
 * @param ready   all of them are good and packed
 */
public record CheckRequest(@NotNull Set<UUID> arrived, boolean ready) {}
