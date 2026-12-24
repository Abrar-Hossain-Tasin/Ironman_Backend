package com.ironman.dto.shop;

import com.ironman.model.PartStep;
import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/**
 * One tap on the board.
 *
 * @param from     where the part was on the screen. A second tap, or somebody who was faster, changes nothing
 * @param ironerId who irons it, if ironing comes now
 */
public record StepRequest(@NotNull PartStep from, UUID ironerId) {}
