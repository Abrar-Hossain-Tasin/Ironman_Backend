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
 * @param heroShown false: the page begins without its top, and there are no slides
 * @param slides    only one, if the top of the page stands still
 */
public record LandingResponse(boolean heroShown, List<Slide> slides, List<News> announcements) {

  /**
   * @param titleBn      empty: the picture says everything
   * @param titleEnd     the last words of the title, in red
   * @param wholePicture nothing of the picture is cut off
   */
  public record Slide(UUID id, String title, String titleBn, String titleEnd, String titleEndBn, String text, String textBn, HeroDrawing drawing, UUID pictureId,
                      boolean wholePicture) {}

  /**
   * @param titleBn      empty: the picture says everything
   * @param pictureWidth in points, like its height. Empty: not known
   * @param wholePicture the picture is the announcement
   * @param couponCode   only for as long as the coupon can be used
   * @param opens        by itself, as soon as somebody comes in
   * @param onPage       its picture stands on the landing page too
   * @param changedAt    whoever closed it before sees it again
   */
  public record News(UUID id, AnnouncementKind kind, String title, String titleBn, String text, String textBn, UUID pictureId, Integer pictureWidth,
                     Integer pictureHeight, boolean wholePicture, String couponCode, LocalDate lastDay, boolean opens, boolean onPage, Instant changedAt) {}
}
