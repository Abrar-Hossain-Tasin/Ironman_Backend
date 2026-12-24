package com.ironman.dto.order;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record OrderNoteRequest(@NotBlank @Size(max = 1000) String body) {}
