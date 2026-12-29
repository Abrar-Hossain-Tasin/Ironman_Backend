package com.ironman.dto.location;

import java.time.Instant;

/**
 * What the owner has decided about the place of a delivery man.
 *
 * @param following whether the shop follows him during the working hours at all
 * @param from      today's working hours, for example "09:00"
 * @param customersSee whether the customer of a visit sees him on the way
 * @param key       empty: not now
 * @param stopAt    the phone stops then at the latest
 */
public record DayKeyResponse(boolean following, String from, String until, boolean customersSee, String key, Instant stopAt) {}
