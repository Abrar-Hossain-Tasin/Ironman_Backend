package com.ironman.dto.shop;

import com.ironman.model.Care;
import jakarta.validation.constraints.Size;
import java.util.Set;

/** Chosen with taps. Words only if nothing else fits. */
public record ConditionRequest(Set<String> marks, Care care, @Size(max = 300) String note) {}
