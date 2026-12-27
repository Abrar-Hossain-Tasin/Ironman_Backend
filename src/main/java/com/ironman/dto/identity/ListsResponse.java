package com.ironman.dto.identity;

import com.ironman.dto.pricing.ChangeResponse;
import java.util.List;

/** The lists for the office, also with what cannot be chosen any more. */
public record ListsResponse(List<Word> expenses, List<Word> marks, List<ChangeResponse> changes) {
  /** @param fixed the system uses it itself, so it cannot be switched off */
  public record Word(String code, String name, String nameBn, boolean fixed, boolean offered, int displayOrder) {}
}
