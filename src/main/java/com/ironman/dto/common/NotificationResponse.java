package com.ironman.dto.common;

import com.ironman.model.MessageKind;
import com.ironman.model.Notification;
import java.time.Instant;
import java.util.UUID;

/**
 * @param kind        what it is about, so that a tap opens the page that fits. Empty: an old one
 * @param referenceId the order that it is about, or nothing
 * @param link        this message on the website, for what the app has no page for. Empty: the address of the website is not set
 */
public record NotificationResponse(
    UUID id,
    String title,
    String body,
    String type,
    MessageKind kind,
    UUID referenceId,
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
        link,
        notification.isRead(),
        notification.getCreatedAt()
    );
  }
}
