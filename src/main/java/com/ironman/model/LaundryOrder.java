package com.ironman.model;

import com.ironman.config.ShopTime;
import jakarta.persistence.CascadeType;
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
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import com.ironman.config.BadRequestException;
import java.time.Duration;
import java.util.EnumSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Predicate;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "orders")
public class LaundryOrder {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "order_number", nullable = false, unique = true, updatable = false, length = 32)
  private String orderNumber;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "customer_id", updatable = false)
  private User customer;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "booked_by", updatable = false)
  private User bookedBy;

  @Enumerated(EnumType.STRING)
  @Column(name = "booked_via", nullable = false)
  private BookedVia bookedVia = BookedVia.website;

  /** From the page that booked it, so that one booking never becomes two orders. */
  @Column(name = "booking_key", updatable = false)
  private UUID bookingKey;

  /** Only {@link com.ironman.service.OrderSteps} changes it. */
  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private OrderStatus status = OrderStatus.booked;

  /** The return day that was promised. It counts for the piece limit of that day. */
  @Column(name = "promised_day", nullable = false)
  private LocalDate promisedDay;

  @Column(name = "special_instructions")
  private String specialInstructions;

  @Column(name = "bag_number")
  private String bagNumber;

  @Column(name = "bag_count")
  private Integer bagCount;

  /** The shop's numbers of the day of the booking. A new delivery charge does not touch this order. */
  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "settings_version", updatable = false)
  private ShopSettings settings;

  @Enumerated(EnumType.STRING)
  @Column(name = "payment_method", nullable = false)
  private PaymentMethod paymentMethod = PaymentMethod.cod;

  /** It was booked to come back on the day of the pickup. */
  @Column(name = "same_day", nullable = false)
  private boolean sameDay;

  /** Empty: the promise runs. {@link com.ironman.service.SameDay} decides. */
  @Enumerated(EnumType.STRING)
  @Column(name = "same_day_result")
  private SameDayResult sameDayResult;

  // The next six and the total are set together, from one bill of PriceRule
  @Column(name = "services_total", nullable = false)
  private BigDecimal servicesTotal;

  @Column(name = "delivery_charge", nullable = false)
  private BigDecimal deliveryCharge;

  @Column(name = "extra_trip_charge", nullable = false)
  private BigDecimal extraTripCharge = BigDecimal.ZERO;

  @Column(name = "same_day_charge", nullable = false)
  private BigDecimal sameDayCharge = BigDecimal.ZERO;

  @Column(name = "discount_amount", nullable = false)
  private BigDecimal discountAmount = BigDecimal.ZERO;

  @Column(name = "credit_amount", nullable = false)
  private BigDecimal creditAmount = BigDecimal.ZERO;

  @Column(name = "total_amount", nullable = false)
  private BigDecimal totalAmount;

  @Column(name = "coupon_code", length = 64)
  private String couponCode;

  /** Only the owner allows it. Empty: nobody has asked. */
  @Column(name = "pay_later_allowed")
  private Boolean payLaterAllowed;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "pay_later_by")
  private User payLaterBy;

  @Column(name = "pay_later_at")
  private Instant payLaterAt;

  @Column(name = "pay_later_reason")
  private String payLaterReason;

  /** Somebody asks the owner for the customer. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "pay_later_asked_by")
  private User payLaterAskedBy;

  @Column(name = "pay_later_asked_at")
  private Instant payLaterAskedAt;

  @Column(name = "pay_later_question")
  private String payLaterQuestion;

  @Column(name = "picked_up_at")
  private Instant pickedUpAt;

  @Column(name = "delivered_at")
  private Instant deliveredAt;

  @Column(name = "closed_at")
  private Instant closedAt;

  @Column(name = "cancelled_at")
  private Instant cancelledAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "cancelled_by")
  private User cancelledBy;

  @Column(name = "cancel_reason")
  private String cancelReason;

  // Cancelled after the pickup: the work stops, the shop counts what is finished, and the customer says yes to the cost
  @Column(name = "stopped_at")
  private Instant stoppedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "stopped_by")
  private User stoppedBy;

  @Column(name = "stop_reason")
  private String stopReason;

  @Column(name = "stop_counted_at")
  private Instant stopCountedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "stop_counted_by")
  private User stopCountedBy;

  @Column(name = "stop_agreed_at")
  private Instant stopAgreedAt;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  private int version;

  @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
  @OrderBy("kind")
  private List<OrderPart> parts = new ArrayList<>();

  @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
  @OrderBy("lineNumber")
  private List<OrderItem> items = new ArrayList<>();

  /** All visits, also the missed ones. */
  @OneToMany(mappedBy = "order", cascade = CascadeType.PERSIST)
  @OrderBy("createdAt")
  private List<Stop> stops = new ArrayList<>();

  @OneToMany(mappedBy = "order")
  @OrderBy("countedAt")
  private List<PieceCount> counts = new ArrayList<>();

  /** Empty before the pickup. */
  @OneToMany(mappedBy = "order")
  private List<Piece> pieces = new ArrayList<>();

  /** Credits that are used here, the one that ends first in front. */
  @OneToMany(mappedBy = "usedOn")
  @OrderBy("expiresOn, givenAt")
  private List<Credit> credits = new ArrayList<>();

  /** The most that the credits of this order can take off, also when the bill grows at the door. */
  public BigDecimal creditsTogether() {
    return credits.stream().map(Credit::getAmount).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  /** Each credit says how much of it was used. One that is not needed after all goes back to the customer. */
  public void spreadCredits() {
    BigDecimal left = creditAmount;
    for (Credit credit : List.copyOf(credits)) {
      BigDecimal used = credit.getAmount().min(left);
      left = left.subtract(used);
      if (used.signum() > 0) {
        credit.use(this, used);
      } else {
        credit.giveBack();
        credits.remove(credit);
      }
    }
  }

  /** The newest visit of this kind. The ones before it did not work out. */
  public Stop visit(StopKind kind) {
    return stops.stream().filter(stop -> stop.getKind() == kind).max(Comparator.comparing(Stop::getTripNumber)).orElseThrow();
  }

  /** Why the trip before this one did not work out: nobody was home, or it was not paid. */
  public StopState missedBefore(Stop visit) {
    return stops.stream().filter(stop -> stop.getKind() == visit.getKind() && stop.getTripNumber() < visit.getTripNumber())
        .max(Comparator.comparing(Stop::getTripNumber)).map(Stop::getState).filter(StopState.MISSED::contains).orElse(null);
  }

  public OrderPart part(PartKind kind) {
    return parts.stream().filter(part -> part.getKind() == kind).findFirst().orElse(null);
  }

  /** A visit that did not work out gets a new time. Else a pickup moves until the delivery man is on the way, a return until the parcel leaves. */
  public boolean canMove(StopKind kind) {
    Stop visit = visit(kind);
    if (kind == StopKind.delivery && restNeedsTime()) {
      return true;
    }
    boolean possible = kind == StopKind.pickup ? status == OrderStatus.booked || status == OrderStatus.pickup_planned
        : !OrderStatus.OVER.contains(status) && !hasLeftWith(visit);
    return StopState.MISSED.contains(visit.getState())
        ? !OrderStatus.OVER.contains(status) : possible && StopState.NOT_BEGUN.contains(visit.getState());
  }

  /** The second trip is free, every one after it costs something. It is free again if the last one was the shop's fault. */
  public BigDecimal nextTripCost(StopKind kind) {
    Stop last = visit(kind);
    if (!StopState.MISSED.contains(last.getState()) || last.isShopAtFault()) {
      return BigDecimal.ZERO;
    }
    long missed = stops.stream()
        .filter(stop -> stop.getKind() == kind && StopState.MISSED.contains(stop.getState()) && !stop.isShopAtFault()).count();
    return missed < 2 ? BigDecimal.ZERO : settings.getExtraTripCharge();
  }

  /** The parcel went out for this visit and is not back in the shop. */
  public boolean hasLeftWith(Stop visit) {
    return pieces.stream().anyMatch(piece -> piece.getDeliveryStop() != null && piece.getDeliveryStop().getId().equals(visit.getId()));
  }

  /** The visit with which the parcel left the shop, until it is back or handed over. */
  public Optional<Stop> parcelVisit() {
    return status != OrderStatus.out_for_delivery ? Optional.empty()
        : pieces.stream().map(Piece::getDeliveryStop).filter(Objects::nonNull).max(Comparator.comparing(Stop::getTripNumber));
  }

  public Optional<User> parcelIsWith() {
    return parcelVisit().map(Stop::getDeliveryMan);
  }

  /** Who has the clothes between the door and the shop, on both ways. */
  public Optional<User> isOutsideWith() {
    return status == OrderStatus.picked_up ? Optional.ofNullable(visit(StopKind.pickup).getDeliveryMan()) : parcelIsWith();
  }

  /** Pieces that came later are packed, and nobody has chosen yet when they come. */
  public boolean restNeedsTime() {
    return status == OrderStatus.ready && EnumSet.of(StopState.done, StopState.cancelled).contains(visit(StopKind.delivery).getState());
  }

  /** What the customer gets with this visit: what has left with it, or what would leave now. */
  public List<Piece> piecesOf(Stop delivery) {
    boolean left = hasLeftWith(delivery);
    return pieces.stream().filter(piece -> left ? piece.getDeliveryStop() != null && piece.getDeliveryStop().getId().equals(delivery.getId())
        : piece.isInTheShop() && !piece.isLate()).toList();
  }

  /** The first parcel has arrived, and everything that stayed here is packed now. */
  public boolean restIsPacked() {
    List<Piece> rest = pieces.stream().filter(Piece::isInTheShop).toList();
    return !rest.isEmpty() && rest.stream().allMatch(piece -> piece.getAcceptedAt() != null);
  }

  /** What holds the order up, while other pieces are as good as ready. The customer can have those first. */
  public List<Piece> piecesThatHoldUp() {
    if (status.compareTo(OrderStatus.sorted) < 0 || status.compareTo(OrderStatus.final_check) > 0) {
      return List.of();
    }
    Predicate<Piece> isBehind = piece -> piece.isAside() || piece.getItem().getPart().getStep().compareTo(PartStep.final_check) < 0;
    List<Piece> open = pieces.stream().filter(piece -> piece.isHere() && !piece.isLate()).toList();
    return open.stream().allMatch(isBehind) ? List.of() : open.stream().filter(piece -> piece.getAcceptedAt() == null).filter(isBehind).toList();
  }

  /** Customers can ask for it only when the order gets late. The office can do it at any time. */
  public boolean canComeInTwo(boolean forOffice) {
    return (forOffice || !ShopTime.today().isBefore(visit(StopKind.delivery).getDay().minusDays(1))) && !piecesThatHoldUp().isEmpty();
  }

  /** Not in the parcel. Nobody pays for it at the door. */
  public BigDecimal priceOfWhatIsNotBroughtBack() {
    boolean left = EnumSet.of(OrderStatus.out_for_delivery, OrderStatus.delivered, OrderStatus.closed).contains(status);
    return pieces.stream().filter(piece -> left ? piece.getDeliveryStop() == null : !piece.isHere() || piece.isLate())
        .map(Piece::getPrice).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  public boolean isPayLater() {
    return Boolean.TRUE.equals(payLaterAllowed);
  }

  /** What was booked, and from the count at the door on what there really is. */
  public int pieceCount() {
    return pickedUpAt == null ? items.stream().mapToInt(OrderItem::getQuantity).sum()
        : (int) pieces.stream().filter(piece -> !PieceMark.NEVER_HERE.contains(piece.getMark())).count();
  }

  /** Empty before the pickup. */
  public Integer countedAtTheDoor(OrderItem item) {
    return pickedUpAt == null ? null : (int) pieces.stream()
        .filter(piece -> piece.isOf(item) && !piece.isExtra() && piece.getMark() != PieceMark.typed_by_mistake)
        .count();
  }

  /** The office booked it for this customer, who called. */
  public boolean isBookedInACallFor(User user) {
    return customer.getId().equals(user.getId()) && !bookedBy.getId().equals(user.getId());
  }

  /** What both sides agreed on last, at the door or later in a call with the office. Empty before the pickup. */
  public PieceCount agreedCount() {
    return counts.stream().filter(count -> count.getKind() != CountKind.shop && count.getStruckAt() == null).reduce((one, later) -> later).orElse(null);
  }

  /** What both sides agreed on at the door. Empty before the pickup. */
  public PieceCount doorCount() {
    return count(CountKind.door);
  }

  /** The second count, when the bag was opened. */
  public PieceCount shopCount() {
    return count(CountKind.shop);
  }

  private PieceCount count(CountKind kind) {
    return counts.stream().filter(count -> count.getKind() == kind && count.getStruckAt() == null).reduce((one, later) -> later).orElse(null);
  }

  /** The parts that have something in them. Of a suit that was booked and not handed over, the part is empty. */
  public List<OrderPart> busyParts() {
    return parts.stream().filter(part -> !part.piecesHere().isEmpty()).toList();
  }

  /** The part that is furthest behind gives the order its status. */
  public PartStep slowestStep() {
    return parts.stream().map(OrderPart::getStep).min(Comparator.naturalOrder()).orElseThrow();
  }

  /** The parcel has to be packed by then. */
  public Instant dueAt() {
    Stop visit = visit(StopKind.delivery);
    return ShopTime.at(visit.getDay(), visit.getWindow().getStartsAt());
  }

  /** Free until the clothes are handed over. After that only the office can stop the work. */
  public boolean canCancel() {
    return OrderStatus.BEFORE_PICKUP.contains(status);
  }

  /** Until then another return day is another promise, and counts for the pieces of that day. */
  public boolean serviceIsNotFinished() {
    return status.compareTo(OrderStatus.ready) < 0;
  }

  /** The office has stopped the work, and the customer has not said yes to the cost yet. */
  public boolean waitsForTheYes() {
    return stoppedAt != null && stopAgreedAt == null;
  }

  /** The first line of everything that works on the clothes. */
  public void mustNotBeStopped() {
    if (waitsForTheYes()) {
      throw new BadRequestException("The customer wants to cancel this order. Please do nothing more until the office says so.");
    }
  }

  public void goesOnAgain() {
    stoppedAt = null;
    stoppedBy = null;
    stopReason = null;
    stopCountedAt = null;
    stopCountedBy = null;
  }

  /** Until then a customer can report something. Empty: nothing is back yet. */
  public Instant canBeReportedUntil() {
    return stops.stream().filter(stop -> stop.getKind() == StopKind.delivery && stop.getState() == StopState.done).map(Stop::getFinishedAt).max(Comparator.naturalOrder())
        .map(last -> last.plus(Duration.ofHours(settings.getClaimHours()))).orElse(null);
  }

  /** The extra price is a part of the bill, until the shop is late. */
  public boolean paysForSameDay() {
    return sameDay && sameDayResult != SameDayResult.off;
  }

  /** The clothes shall still come back on the day of the pickup. */
  public boolean sameDayIsOpen() {
    return sameDay && sameDayResult == null;
  }

  /** So many hours after the pickup everything can be done. Empty: something in it is never done on the same day. */
  public Optional<Integer> sameDayHours() {
    return itemsInUse().stream().anyMatch(item -> item.getServiceCategory().getSameDayHours() == null) ? Optional.empty()
        : itemsInUse().stream().map(item -> item.getServiceCategory().getSameDayHours()).max(Comparator.naturalOrder());
  }

  /** Before the pickup without the lines that the office has set to nothing. */
  public List<OrderItem> itemsInUse() {
    return pickedUpAt != null ? items : items.stream().filter(item -> item.getQuantity() > 0).toList();
  }

  /** So many days the slowest service of this order takes. None, if nothing is done any more. */
  public int serviceDays() {
    return stopAgreedAt != null ? 0 : itemsInUse().stream().mapToInt(item -> item.getServiceCategory().getServiceDays()).max().orElse(0);
  }
}
