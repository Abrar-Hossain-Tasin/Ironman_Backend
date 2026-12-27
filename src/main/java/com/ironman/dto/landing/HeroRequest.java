package com.ironman.dto.landing;

import jakarta.validation.constraints.NotNull;
import java.util.List;
import java.util.UUID;

/**
 * @param shown  false: the landing page begins without its top. Empty: as before
 * @param moves  false: only the first slide is shown, and it stands still
 * @param slides all of them in their new order
 */
public record HeroRequest(Boolean shown, boolean moves, @NotNull List<UUID> slides) {}
