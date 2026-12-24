package com.ironman.dto.user;

import com.ironman.model.UserSession;
import java.time.Instant;
import java.util.UUID;

/** @param thisOne the phone or browser that asks */
public record SessionResponse(
    UUID id,
    String device,
    Instant startedAt,
    Instant lastUsedAt,
    boolean thisOne
) {
  public static SessionResponse from(UserSession session, UUID current) {
    return new SessionResponse(session.getId(), session.getDevice(), session.getStartedAt(), session.getLastUsedAt(),
        session.getId().equals(current));
  }
}
