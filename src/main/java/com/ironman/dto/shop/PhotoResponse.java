package com.ironman.dto.shop;

import com.ironman.model.Photo;
import com.ironman.model.PhotoPurpose;
import java.time.Instant;
import java.util.UUID;

/**
 * The picture itself comes from {@code GET /photos/{id}}.
 *
 * @param takenBy only for the people of the shop
 */
public record PhotoResponse(UUID id, PhotoPurpose purpose, Instant takenAt, String takenBy) {
  public static PhotoResponse from(Photo photo, boolean withName) {
    return new PhotoResponse(photo.getId(), photo.getPurpose(), photo.getTakenAt(), withName ? photo.getTakenBy().getFullName() : null);
  }
}
