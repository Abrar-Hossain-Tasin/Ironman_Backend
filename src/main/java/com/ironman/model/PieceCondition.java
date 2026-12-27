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
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.Formula;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;
import org.hibernate.annotations.SQLRestriction;

/** What somebody saw on a piece. It is never changed: who sees more writes one more. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "piece_conditions")
@SQLRestriction("struck_at is null")
public class PieceCondition {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "piece_id")
  private Piece piece;

  /** Codes of the list "mark", see {@link ListWord}. */
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Column(nullable = false, columnDefinition = "text[]")
  private List<String> marks = List.of();

  /** Their names, for a text. Of a new row whoever makes it sets them. */
  @Formula("(select string_agg(w.name, ', ' order by w.display_order) from app.list_words w where w.list = 'mark' and w.code = any(marks))")
  private String markNames;

  @Enumerated(EnumType.STRING)
  private Care care;

  private String note;

  /** The work had begun, so nobody can say if it is old. */
  @Column(name = "found_in_work", nullable = false)
  private boolean foundInWork;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "recorded_by")
  private User recordedBy;

  @Column(name = "recorded_at", nullable = false)
  private Instant recordedAt = Instant.now();

  @Column(name = "saved_at", nullable = false)
  private Instant savedAt = Instant.now();

  /** It was a mistake, for example on the wrong piece. From then on nobody sees it. */
  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  /** More than a sign for the ironer. */
  public boolean saysWhat() {
    return !marks.isEmpty() || note != null;
  }
}
