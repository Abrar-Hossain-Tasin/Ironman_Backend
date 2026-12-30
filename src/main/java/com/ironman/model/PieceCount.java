package com.ironman.model;

import jakarta.persistence.CollectionTable;
import jakarta.persistence.Column;
import jakarta.persistence.ElementCollection;
import jakarta.persistence.Embeddable;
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
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** Somebody counted the pieces of an order. A count is never changed: a wrong one is struck out. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "counts")
public class PieceCount {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private CountKind kind;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "counted_by")
  private User countedBy;

  /** The customer, or the person whom the customer named. */
  @Column(name = "agreed_name")
  private String agreedName;

  @Enumerated(EnumType.STRING)
  @Column(name = "agreed_how")
  private AgreedHow agreedHow;

  /** The amount that was on the screen or the slip at the yes. */
  @Column(name = "agreed_total")
  private BigDecimal agreedTotal;

  @Column(name = "slip_number")
  private String slipNumber;

  private String reason;

  @Column(name = "counted_at", nullable = false)
  private Instant countedAt;

  @Column(name = "saved_at", nullable = false, updatable = false)
  private Instant savedAt = Instant.now();

  /** It was a wrong count, and the bag was counted once more. */
  @Column(name = "struck_at")
  private Instant struckAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "struck_by")
  private User struckBy;

  @Column(name = "struck_reason")
  private String struckReason;

  @ElementCollection
  @CollectionTable(name = "count_lines", joinColumns = @JoinColumn(name = "count_id"))
  private List<Line> lines = new ArrayList<>();

  public void strike(User who, String why) {
    this.struckAt = Instant.now();
    this.struckBy = who;
    this.struckReason = why;
  }

  public int of(OrderItem item) {
    return lines.stream().filter(line -> line.item.getId().equals(item.getId())).mapToInt(Line::getQuantity).sum();
  }

  /** So many pieces of one line. */
  @Getter
  @NoArgsConstructor
  @Embeddable
  public static class Line {
    @Column(name = "order_id", nullable = false)
    private UUID orderId;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_item_id")
    private OrderItem item;

    @Column(nullable = false)
    private int quantity;

    public Line(OrderItem item, int quantity) {
      this.orderId = item.getOrder().getId();
      this.item = item;
      this.quantity = quantity;
    }
  }
}
