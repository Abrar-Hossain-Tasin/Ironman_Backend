package com.ironman.dto.order;

import jakarta.validation.constraints.Size;

public record CancelRequest(@Size(max = 300) String reason) {}
