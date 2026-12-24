package com.ironman.dto.shop;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

public record IronerRequest(@NotNull UUID ironerId) {}
