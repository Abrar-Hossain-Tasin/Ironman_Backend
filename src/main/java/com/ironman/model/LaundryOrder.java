package com.ironman.model;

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
import java.util.List;
import java.util.UUID;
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

  // The next five and the total are set together, from one bill of PriceRule
  @Column(name = "services_total", nullable = false)
  private BigDecimal servicesTotal;

  @Column(name = "delivery_charge", nullable = false)
  private BigDecimal deliveryCharge;

  @Column(name = "extra_trip_charge", nullable = false)
  private BigDecimal extraTripCharge = BigDecimal.ZERO;

  @Column(name = "discount_amount", nullable = false)
  private BigDecimal discountAmount = BigDecimal.ZERO;

  @Column(name = "credit_amount", nullable = false)
  private BigDecimal creditAmount = BigDecimal.ZERO;

  @Column(name = "total_amount", nullable = false)
  private BigDecimal totalAmount;

  @Column(name = "coupon_code", length = 64)
  private String couponCode;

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

  /** The newest visit of this kind. The ones before it did not work out. */
  public Stop visit(StopKind kind) {
    return stops.stream().filter(stop -> stop.getKind() == kind).max(Comparator.comparing(Stop::getTripNumber)).orElseThrow();
  }

  public OrderPart part(PartKind kind) {
    return parts.stream().filter(part -> part.getKind() == kind).findFirst().orElse(null);
  }

  /** A pickup until the delivery man is on the way, a delivery until the parcel leaves the shop. */
  public boolean canMove(StopKind kind) {
    boolean stillPossible = kind == StopKind.pickup
        ? status == OrderStatus.booked || status == OrderStatus.pickup_planned
        : OrderStatus.BEFORE_PICKUP.contains(status) || status == OrderStatus.picked_up || OrderStatus.IN_THE_SHOP.contains(status)
            || status == OrderStatus.delivery_planned;
    return stillPossible && StopState.NOT_BEGUN.contains(visit(kind).getState());
  }

  /** Free until the clothes are handed over. After that only the office can stop the work. */
  public boolean canCancel() {
    return OrderStatus.BEFORE_PICKUP.contains(status);
  }

  /** So many days the slowest service of this order takes. */
  public int serviceDays() {
    return items.stream().mapToInt(item -> item.getServiceCategory().getServiceDays()).max().orElse(0);
  }
}
