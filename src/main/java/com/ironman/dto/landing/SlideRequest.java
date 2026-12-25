package com.ironman.dto.landing;

import com.ironman.model.HeroDrawing;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.util.UUID;

/**
 * The top of the landing page has room for this much text and no more.
 *
 * @param titleEnd the last words of the title, in red
 * @param drawing  shown if there is no picture
 */
public record SlideRequest(@Size(max = 60) String title, @NotBlank @Size(max = 60) String titleBn, @Size(max = 40) String titleEnd, @Size(max = 40) String titleEndBn,
                           @Size(max = 200) String text, @Size(max = 200) String textBn, @NotNull HeroDrawing drawing, UUID pictureId, boolean active) {}
