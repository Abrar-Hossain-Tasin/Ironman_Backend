package com.ironman.dto.common;

import jakarta.validation.constraints.NotBlank;

/** @param ownPassword of the person who does it, only needed to switch on the account of an admin */
public record ReasonRequest(@NotBlank String reason, String ownPassword) {}
