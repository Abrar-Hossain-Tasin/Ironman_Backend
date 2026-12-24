package com.ironman.dto.shop;

import com.ironman.model.PieceMark;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** @param from what the screen showed. Nobody can tap the same step twice */
public record PieceDoneRequest(@NotNull PieceMark from, UUID ironerId) {}
