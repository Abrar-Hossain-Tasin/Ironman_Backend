package com.ironman.dto.message;

import com.ironman.model.MessageKind;
import jakarta.validation.constraints.NotNull;

/** Whether this kind of message comes to the owner. */
public record OwnerMessageChoice(@NotNull MessageKind kind, @NotNull Boolean wanted) {}
