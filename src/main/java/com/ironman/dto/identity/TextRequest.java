package com.ironman.dto.identity;

import com.ironman.config.SaysWhy;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Both languages empty: again as the system brings it.
 *
 * @param key   for example "site.steps.1.title", "policy.terms" or "message.Your order {0}"
 * @param shown false: the page leaves it out. Empty: it is shown
 */
public record TextRequest(@NotBlank @Size(max = 300) String key, @Size(max = 30_000) String english, @Size(max = 30_000) String bangla, Boolean shown,
                          @SaysWhy @Size(max = 500) String reason) {}
