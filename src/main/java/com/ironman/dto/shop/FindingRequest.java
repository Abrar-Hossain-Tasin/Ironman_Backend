package com.ironman.dto.shop;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * What the office does with something that was found during the work.
 *
 * @param told  true: the customer was called and now reads the words. false: there is nothing to tell, and the words say why
 */
public record FindingRequest(@NotNull Boolean told, @NotBlank @Size(max = 500) String words) {}
