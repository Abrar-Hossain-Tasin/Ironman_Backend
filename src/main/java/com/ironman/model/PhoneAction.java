package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.FetchType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.ManyToOne;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * One tap of a delivery man. The phone makes the id and sends it again with every retry, so the same
 * tap counts once. The row is saved together with the work. If the work was not possible any more, the row
 * keeps what was typed until the office has looked at it.
 */
@Getter
@NoArgsConstructor
@Entity
@Table(name = "client_actions")
public class PhoneAction {
  @Id
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "user_id", updatable = false)
  private User user;

  @Column(nullable = false, updatable = false)
  private String action;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "order_id", updatable = false)
  private LaundryOrder order;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "stop_id", updatable = false)
  private Stop stop;

  @Column(name = "done_at", nullable = false, updatable = false)
  private Instant doneAt;

  @Column(name = "received_at", nullable = false, updatable = false)
  private Instant receivedAt = Instant.now();

  @Column(name = "was_done", nullable = false)
  private boolean wasDone = true;

  @Enumerated(EnumType.STRING)
  @Column(name = "to_check")
  private ToCheck toCheck;

  @JdbcTypeCode(SqlTypes.JSON)
  private Map<String, Object> input;

  /** Why it was refused, so that a second try gets the same answer. */
  @JdbcTypeCode(SqlTypes.JSON)
  private Map<String, Object> answer;

  @Column(name = "settled_at")
  private Instant settledAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "settled_by")
  private User settledBy;

  @Column(name = "settled_note")
  private String settledNote;

  /** A step that was not possible any more. */
  public static PhoneAction refused(UUID id, User user, String action, Stop stop, Instant doneAt, ToCheck why,
                                    Map<String, Object> input, String reason, String brokenRule) {
    var tap = new PhoneAction();
    tap.id = id;
    tap.user = user;
    tap.action = action;
    tap.stop = stop;
    tap.order = stop == null ? null : stop.getOrder();
    tap.doneAt = doneAt;
    tap.wasDone = false;
    tap.toCheck = why;
    tap.input = input;
    tap.answer = brokenRule == null ? Map.of("detail", reason) : Map.of("detail", reason, "rule", brokenRule);
    return tap;
  }

  /** The step counts, and still somebody has to look at it. */
  public void lookAtIt(ToCheck why, Map<String, Object> typed, String reason) {
    toCheck = why;
    input = typed;
    answer = Map.of("detail", reason);
  }

  public String reason() {
    return answer == null ? null : (String) answer.get("detail");
  }

  public String rule() {
    return answer == null ? null : (String) answer.get("rule");
  }

  public void settle(User who, String note) {
    settledAt = Instant.now();
    settledBy = who;
    settledNote = note;
  }
}
