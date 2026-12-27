package com.ironman.dto.location;

import java.time.Instant;

/** @param until the phone stops then at the latest */
public record PlaceKeyResponse(String key, Instant until) {}
