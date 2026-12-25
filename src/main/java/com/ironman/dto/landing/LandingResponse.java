package com.ironman.dto.landing;

import com.ironman.model.AnnouncementKind;
import com.ironman.model.HeroDrawing;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * What everybody sees now. A missing English text means that the Bangla one is shown.
 *
 * @param slides only one, if the top of the page stands still
 */
public record LandingResponse(List<Slide> slides, List<News> announcements) {

  /** @param titleEnd the last words of the title, in red */
  public record Slide(UUID id, String title, String titleBn, String titleEnd, String titleEndBn, String text, String textBn, HeroDrawing drawing, UUID pictureId) {}

  /**
   * @param couponCode only for as long as the coupon can be used
   * @param opens      by itself, as soon as somebody comes in
   * @param changedAt  whoever closed it before sees it again
   */
  public record News(UUID id, AnnouncementKind kind, String title, String titleBn, String text, String textBn, UUID pictureId, String couponCode, LocalDate lastDay,
                     boolean opens, Instant changedAt) {}
}
