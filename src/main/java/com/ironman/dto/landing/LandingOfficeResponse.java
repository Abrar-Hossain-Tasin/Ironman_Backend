package com.ironman.dto.landing;

import com.ironman.model.AnnouncementKind;
import com.ironman.model.HeroDrawing;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/**
 * The landing page for the office, also with what is switched off.
 *
 * @param announcements what runs comes first, then what comes later, then the rest
 * @param coupons       that every customer may know. Only these can stand in an announcement
 */
public record LandingOfficeResponse(boolean heroShown, boolean heroMoves, List<Slide> slides, List<News> announcements, List<CouponName> coupons) {

  /** @param changedBy empty: as it was at the beginning */
  public record Slide(UUID id, String title, String titleBn, String titleEnd, String titleEndBn, String text, String textBn, HeroDrawing drawing, UUID pictureId,
                      boolean wholePicture, boolean active, String changedBy, Instant changedAt) {}

  public record News(UUID id, AnnouncementKind kind, String title, String titleBn, String text, String textBn, UUID pictureId, boolean wholePicture, UUID couponId, boolean opens,
                     boolean onPage, LocalDate firstDay, LocalDate lastDay, boolean active, State state, String changedBy, Instant changedAt) {}

  public record CouponName(UUID id, String code, String description) {}

  /** What the switch and the days mean today. */
  public enum State {
    running,
    coming,
    off,
    over
  }
}
