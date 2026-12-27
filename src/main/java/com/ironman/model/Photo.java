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
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.SQLRestriction;

/** The file lies in a private store. Only the backend gives it out, to people who may see the order. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "photos")
@SQLRestriction("struck_at is null")
public class Photo {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "piece_id")
  private Piece piece;

  /** The report of the customer that it belongs to. */
  @Column(name = "issue_id")
  private UUID issueId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PhotoPurpose purpose;

  @Column(name = "storage_path", nullable = false)
  private String storagePath;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "taken_by")
  private User takenBy;

  @Column(name = "taken_at", nullable = false)
  private Instant takenAt;

  /** Later than {@link #takenAt}, if it waited on the phone. */
  @Column(name = "saved_at", nullable = false)
  private Instant savedAt = Instant.now();

  /** It was a mistake, for example on the wrong piece. From then on nobody sees it. */
  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;
}
