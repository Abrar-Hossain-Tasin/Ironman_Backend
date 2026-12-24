package com.ironman.dto.pricing;

import java.time.Instant;

/**
 * One change of what the shop decides about itself.
 *
 * @param about the day, or the name of the service, the cloth type or the area
 * @param by    "The system" if nobody signed in did it
 */
public record ChangeResponse(Instant at, String by, String subject, String about, String what, String oldValue, String newValue, String reason) {}
