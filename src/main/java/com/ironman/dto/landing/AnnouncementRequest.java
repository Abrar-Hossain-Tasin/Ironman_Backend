package com.ironman.dto.landing;

import com.ironman.model.AnnouncementKind;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.LocalDate;
import java.util.UUID;

/**
 * @param opens   by itself, as soon as somebody comes in. False: only a line at the top
 * @param lastDay this day too. Empty: until somebody switches it off
 */
public record AnnouncementRequest(@NotNull AnnouncementKind kind, @Size(max = 80) String title, @NotBlank @Size(max = 80) String titleBn,
                                  @Size(max = 500) String text, @Size(max = 500) String textBn, UUID pictureId, UUID couponId, boolean opens,
                                  @NotNull LocalDate firstDay, LocalDate lastDay, boolean active) {}
