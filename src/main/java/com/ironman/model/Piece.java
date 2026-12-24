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
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One piece of clothing, from the count at the door on. It is where its part or its order is, unless it has a mark. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "pieces")
public class Piece {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id", updatable = false)
  private LaundryOrder order;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_item_id", updatable = false)
  private OrderItem item;

  /** On the tag that is fixed when the bag is opened. The number is free again when the piece is packed. */
  @Column(name = "tag_number")
  private Integer tagNumber;

  /** What the customer pays for this piece now. */
  @Column(nullable = false)
  private BigDecimal price;

  /** Why it is not the price of its line. */
  @Column(name = "price_reason")
  private String priceReason;

  @Enumerated(EnumType.STRING)
  private PieceMark mark;

  /** Found in the bag, but not in the count at the door. */
  @Column(name = "is_extra", nullable = false, updatable = false)
  private boolean extra;

  /** Only if another ironer has it than the rest. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ironer_id")
  private User ironer;

  /** At the packer. */
  @Column(name = "arrived_at")
  private Instant arrivedAt;

  /** Good, and packed. */
  @Column(name = "accepted_at")
  private Instant acceptedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "accepted_by")
  private User acceptedBy;

  @Column(nullable = false)
  private int round = 1;

  /** The customer takes the finished pieces first. */
  @Column(name = "later_agreed_at")
  private Instant laterAgreedAt;

  /** The visit with which it left the shop. Empty again when it comes back. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "delivery_stop_id")
  private Stop deliveryStop;

  @Column(name = "missing_since")
  private Instant missingSince;

  /** Where it was before it was missed, and who had it. */
  @Column(name = "last_place")
  private String lastPlace;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "last_person_id")
  private User lastPerson;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Version
  private int version;

  /** Compared by id, because Hibernate can stand in for either of the two. */
  public boolean isOf(OrderItem line) {
    return item.getId().equals(line.getId());
  }

  /** In the shop, and not lost on the way. */
  public boolean isHere() {
    return !PieceMark.NOT_HERE.contains(mark);
  }

  /** One piece of this line, at the price of the booking. */
  public Piece(OrderItem item) {
    this.order = item.getOrder();
    this.item = item;
    this.price = item.getUnitPrice();
  }

  /** Found in the bag, but not in the count at the door. It costs nothing until the customer has said yes. */
  public static Piece foundInTheBag(OrderItem item) {
    var piece = new Piece(item);
    piece.extra = true;
    piece.mark = PieceMark.waiting;
    piece.price = BigDecimal.ZERO;
    piece.priceReason = "Not in the count at the door, waits for the customer's yes";
    return piece;
  }

  public void isMissing(String lastPlace, User lastPerson) {
    this.mark = PieceMark.missing;
    this.missingSince = Instant.now();
    this.lastPlace = lastPlace;
    this.lastPerson = lastPerson;
    this.arrivedAt = null;
  }

  public void isFound() {
    this.mark = price.signum() == 0 ? PieceMark.refused : null; // nothing is done with a piece that costs nothing
    this.missingSince = null;
    this.lastPlace = null;
    this.lastPerson = null;
  }
}
