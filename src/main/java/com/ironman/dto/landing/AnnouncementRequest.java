package com.ironman.dto.landing;

import com.ironman.model.AnnouncementKind;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param titleBn      empty only if the picture says everything
 * @param wholePicture the picture is a design of the shop with words in it, and it is the announcement
 * @param opens        by itself, as soon as somebody comes in. False: only a line at the top
 * @param onPage       its picture stands on the landing page too
 * @param lastDay      this day too. Empty: until somebody switches it off
 */
public record AnnouncementRequest(@NotNull AnnouncementKind kind, @Size(max = 80) String title, @Size(max = 80) String titleBn,
                                  @Size(max = 500) String text, @Size(max = 500) String textBn, UUID pictureId, boolean wholePicture, UUID couponId, boolean opens, boolean onPage,
                                  @NotNull LocalDate firstDay, LocalDate lastDay, boolean active) {}
