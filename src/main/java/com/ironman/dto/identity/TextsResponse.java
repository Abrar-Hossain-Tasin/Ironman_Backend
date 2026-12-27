package com.ironman.dto.identity;

import java.time.Instant;
import java.util.List;

/** What the office has written itself, and the older versions, the newest first. */
public record TextsResponse(List<Text> now, List<Text> before) {
  public record Text(String key, String english, String bangla, boolean shown, Instant at, String by, String reason) {}
}
