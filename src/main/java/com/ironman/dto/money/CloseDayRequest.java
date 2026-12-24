package com.ironman.dto.money;

import jakarta.validation.constraints.Size;

public record CloseDayRequest(@Size(max = 500) String note) {}
