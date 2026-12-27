package com.ironman.dto.identity;

import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who the shop is, for every page. What is empty is shown as the pages bring it.
 *
 * @param texts what the office has written itself, by its key without "site."
 * @param marks what can be seen on a piece. Also what cannot be chosen any more, because old entries have it
 */
public record ShopResponse(String name, String nameBn, String tagline, String taglineBn, String address, String addressBn, String city, String cityBn,
                           String mainColor, String accentColor, Logo logo, Map<String, Text> texts, List<Word> marks) {
  /** @param clear one can see through its background */
  public record Logo(UUID id, int width, int height, boolean clear) {}

  /** @param shown false: the page leaves it out */
  public record Text(String english, String bangla, boolean shown) {}

  public record Word(String code, String name, String nameBn, boolean fixed, boolean offered) {}
}
