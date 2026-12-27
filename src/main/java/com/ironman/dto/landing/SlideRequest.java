package com.ironman.dto.landing;

import com.ironman.model.HeroDrawing;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * The top of the landing page has room for this much text and no more.
 *
 * @param titleBn      empty only if the picture says everything
 * @param titleEnd     the last words of the title, in red
 * @param drawing      shown if there is no picture
 * @param wholePicture the picture is a design of the shop with words in it, so nothing of it is cut off
 */
public record SlideRequest(@Size(max = 60) String title, @Size(max = 60) String titleBn, @Size(max = 40) String titleEnd, @Size(max = 40) String titleEndBn,
                           @Size(max = 200) String text, @Size(max = 200) String textBn, @NotNull HeroDrawing drawing, UUID pictureId, boolean wholePicture, boolean active) {}
