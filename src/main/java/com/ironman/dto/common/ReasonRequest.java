package com.ironman.dto.common;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/** @param ownPassword of the person who does it, only needed to switch on the account of an admin */
public record ReasonRequest(@NotBlank @Size(max = 500) String reason, String ownPassword) {}
