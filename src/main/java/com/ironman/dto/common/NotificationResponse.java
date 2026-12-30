package com.ironman.dto.common;

import com.ironman.model.MessageKind;
import com.ironman.model.Notification;
import java.time.Instant;
import java.util.UUID;

/**
 * @param kind        what it is about, so that a tap opens the page that fits. Empty: an old one
 * @param referenceId the order that it is about, or nothing
 * @param pieceId     the single piece of this order that it is about, or nothing
 * @param link        this message on the website, for apps up to 0.2.0, which have no pages of the office. Empty: the address of the website is not set
 */
public record NotificationResponse(
    UUID id,
    String title,
    String body,
    String type,
    MessageKind kind,
    UUID referenceId,
    UUID pieceId,
    String link,
    boolean read,
    Instant createdAt
) {
  public static NotificationResponse from(Notification notification, String link, String language) {
    boolean bangla = !"en".equals(language) && notification.getTitleBn() != null;
    return new NotificationResponse(
        notification.getId(),
        bangla ? notification.getTitleBn() : notification.getTitle(),
        bangla ? notification.getBodyBn() : notification.getBody(),
        notification.getType(),
        notification.getKind(),
        notification.getReferenceId(),
        notification.getPieceId(),
        link,
        notification.isRead(),
        notification.getCreatedAt()
    );
  }
}
