package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One message to one person on one way. It is saved together with the change it tells about, and sent afterwards. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "message_outbox")
public class OutboxMessage {
  /** How long to wait after a try that did not work. After the last one the office takes care of it. */
  private static final List<Duration> AGAIN_AFTER =
      List.of(Duration.ofMinutes(1), Duration.ofMinutes(5), Duration.ofMinutes(30), Duration.ofHours(2));
  /** For the time of one try nobody else takes the message. */
  private static final Duration ONE_TRY = Duration.ofMinutes(2);

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id")
  private User user;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  /** Only the id of the same message at the bell. */
  @Column(name = "notification_id")
  private UUID notificationId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private MessageKind kind;

  @Enumerated(EnumType.STRING)
  @Column(name = "channel", nullable = false)
  private MessageWay way;

  /** Phone number or e-mail address. Empty for the app. */
  @Column(name = "send_to")
  private String sendTo;

  /** Empty for an SMS, where the text stands alone. */
  private String title;

  @Column(nullable = false)
  private String body;

  /** The database refuses the same key a second time, so nobody hears the same thing twice. */
  @Column(name = "dedupe_key", nullable = false)
  private String dedupeKey;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private MessageState state = MessageState.waiting;

  @Column(nullable = false)
  private int attempts;

  @Column(name = "next_try_at", nullable = false)
  private Instant nextTryAt = Instant.now();

  @Column(name = "drop_after")
  private Instant dropAfter;

  @Column(name = "last_error")
  private String lastError;

  /** A test sender took it, so nobody got it. */
  @Column(name = "only_test", nullable = false)
  private boolean onlyTest;

  @Column(name = "done_at")
  private Instant doneAt;

  /** Who made the call, or told the person when the message did not arrive. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "done_by")
  private User doneBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();

  public void isTried(Instant now) {
    attempts++;
    nextTryAt = now.plus(ONE_TRY);
  }

  public void isSent(boolean really) {
    onlyTest = !really;
    lastError = null;
    done(null);
  }

  /** It goes on another way instead. */
  public void isReplaced(String why) {
    state = MessageState.dropped;
    lastError = why;
  }

  public void isNotSent(String error, Instant now) {
    lastError = error;
    if (attempts > AGAIN_AFTER.size()) {
      state = MessageState.failed;
    } else {
      nextTryAt = now.plus(AGAIN_AFTER.get(attempts - 1));
    }
  }

  /** Somebody in the office has told the person. */
  public void isToldBy(User who) {
    done(who);
  }

  /** The office has to do something about it. */
  public boolean isForTheOffice() {
    return state == MessageState.failed || way == MessageWay.call && state == MessageState.waiting;
  }

  private void done(User who) {
    state = MessageState.done;
    doneAt = Instant.now();
    doneBy = who;
  }
}
