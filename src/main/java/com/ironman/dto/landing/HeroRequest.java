package com.ironman.dto.landing;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * @param moves  false: only the first slide is shown, and it stands still
 * @param slides all of them in their new order
 */
public record HeroRequest(boolean moves, @NotNull List<UUID> slides) {}
