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
import jakarta.persistence.OneToMany;
import jakarta.persistence.OrderBy;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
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

  /** How far it was when the customer cancelled the order. Empty: nobody has cancelled. */
  @Enumerated(EnumType.STRING)
  @Column(name = "done_when_stopped")
  private DoneWhenStopped doneWhenStopped;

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

  @OneToMany(mappedBy = "piece")
  @OrderBy("recordedAt")
  private List<PieceCondition> conditions = new ArrayList<>();

  @OneToMany(mappedBy = "piece")
  @OrderBy("askedAt")
  private List<PieceQuestion> questions = new ArrayList<>();

  @OneToMany(mappedBy = "piece")
  @OrderBy("id")
  private List<PieceCheck> checks = new ArrayList<>();

  @OneToMany(mappedBy = "piece")
  @OrderBy("takenAt")
  private List<Photo> photos = new ArrayList<>();

  @OneToMany(mappedBy = "piece")
  @OrderBy("decidedAt")
  private List<FindingDecision> findingDecisions = new ArrayList<>();

  /** Compared by id, because Hibernate can stand in for either of the two. */
  public boolean isOf(OrderItem line) {
    return item.getId().equals(line.getId());
  }

  /** In the shop, and not lost on the way. */
  public boolean isHere() {
    return !PieceMark.NOT_HERE.contains(mark);
  }

  /** It goes its own way, while the others go on. */
  public boolean isAside() {
    return PieceMark.ASIDE.contains(mark);
  }

  /** The customer takes the others first, and this one is not packed yet. */
  public boolean isLate() {
    return laterAgreedAt != null && acceptedAt == null;
  }

  /** In the shop, or never left it. The parcel of the order can be gone already. */
  public boolean isInTheShop() {
    return isHere() && deliveryStop == null;
  }

  /** The question about a stain that nobody has answered yet. */
  public Optional<PieceQuestion> openQuestion() {
    return questions.stream().filter(question -> question.getAnswer() == null).findFirst();
  }

  /** Found in the bag, and the office still asks if it shall be done. */
  public boolean isTooMuch() {
    return extra && mark == PieceMark.waiting && openQuestion().isEmpty();
  }

  /** Something was found during the work, and the office has not dealt with it yet. */
  public boolean hasFindingToTell() {
    Instant until = findingDecisions.stream().map(FindingDecision::getDecidedAt).max(Comparator.naturalOrder()).orElse(Instant.MIN);
    return conditions.stream().anyMatch(one -> one.isFoundInWork() && one.saysWhat() && one.getSavedAt().isAfter(until))
        || photos.stream().anyMatch(one -> one.getPurpose() == PhotoPurpose.found && one.getSavedAt().isAfter(until));
  }

  /** Photos from before the work at once, those of a finding only when the office has talked to the customer about it. */
  public boolean isForTheCustomer(Photo photo) {
    return photo.getPurpose() == PhotoPurpose.condition || photo.getPurpose() == PhotoPurpose.found
        && findingDecisions.stream().anyMatch(told -> told.isCustomerTold() && !photo.getSavedAt().isAfter(told.getDecidedAt()));
  }

  /** The newest sign for the ironer. */
  public Care care() {
    return conditions.stream().map(PieceCondition::getCare).filter(Objects::nonNull).reduce((one, later) -> later).filter(care -> care != Care.normal).orElse(null);
  }

  public boolean needsIroning() {
    return mark != PieceMark.refused && (doneWhenStopped == null || doneWhenStopped == DoneWhenStopped.finished) && care() != Care.no_iron && item.getServiceCategory().isNeedsIroning();
  }

  /** Who ironed it, or shall do it. Empty: nobody. */
  /** Nothing is done with it while the others are still in work. Somebody has to carry it to the packer, where it is safe. */
  public boolean isRefusedAlone() {
    return mark == PieceMark.refused && !isLate() && item.getPart().getStep().compareTo(PartStep.final_check) < 0;
  }

  public User ironedBy() {
    return !needsIroning() ? null : ironer != null ? ironer : item.getPart().getIroner();
  }

  /** Dry cleaning, sarees, silk, wool, and everything with a stain or damage. A missing photo is only a warning. */
  public boolean needsPhoto() {
    return photos.isEmpty() && mark != PieceMark.refused && (item.getPart().getKind() == PartKind.dry_cleaning || item.getClothingType().isAlwaysPhoto()
        || conditions.stream().anyMatch(condition -> !condition.getMarks().isEmpty()));
  }

  /**
   * It joins the others again. If they are further, it gets a mark and goes behind them.
   *
   * @param missing the first step that has not been done with it
   */
  public void goesOnFrom(PartStep missing) {
    ServiceCategory service = item.getServiceCategory();
    PartStep next = missing.compareTo(PartStep.cleaning) <= 0 && service.isNeedsCleaning() ? PartStep.cleaning
        : missing.compareTo(PartStep.ironing) <= 0 && service.isNeedsIroning() ? PartStep.ironing : PartStep.final_check;
    boolean behind = next != PartStep.final_check && item.getPart().getStep().compareTo(next) > 0;
    mark = !behind ? null : next == PartStep.cleaning ? PieceMark.again_cleaning : PieceMark.again_ironing;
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

  /** The bag was counted wrong when it was opened. What was too much in that count never was in this order. */
  public void wasCountedWrong() {
    neverCame();
    this.tagNumber = null;
  }

  /** The count at the door was wrong. Nobody pays for it, and nobody looks for it. */
  public void neverCame() {
    this.mark = PieceMark.not_handed_over;
    this.price = BigDecimal.ZERO;
    this.priceReason = "It was never handed over";
    this.missingSince = null;
    this.lastPlace = null;
    this.lastPerson = null;
  }

  public void isFound() {
    if (price.signum() == 0) {
      this.mark = PieceMark.refused; // nothing is done with a piece that costs nothing
    } else {
      goesOnFrom("final_check".equals(lastPlace) ? PartStep.final_check : "ironing".equals(lastPlace) ? PartStep.ironing : PartStep.sorted);
    }
    this.missingSince = null;
    this.lastPlace = null;
    this.lastPerson = null;
  }
}
