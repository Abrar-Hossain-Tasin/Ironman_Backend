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
import java.time.LocalDate;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.UpdateTimestamp;

/**
 * One visit to the door. It has its own copy of the address, so a later change in the address book does
 * not send anybody to another house. A missed visit stays as it was, the next one is a new row.
 */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "stops")
public class Stop {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private StopKind kind;

  @Column(name = "trip_number", nullable = false)
  private int tripNumber = 1;

  @Column(nullable = false)
  private LocalDate day;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "window_id")
  private TimeWindow window;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "delivery_man_id")
  private User deliveryMan;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private StopState state = StopState.open;

  /** From the third trip on. */
  @Column(nullable = false)
  private BigDecimal charge = BigDecimal.ZERO;

  /** Came outside the window, or did not call: the next trip is free. */
  @Column(name = "shop_at_fault", nullable = false)
  private boolean shopAtFault;

  @Column(name = "contact_name", nullable = false)
  private String contactName;

  @Column(name = "contact_phone")
  private String contactPhone;

  @Column(name = "address_line1", nullable = false)
  private String addressLine1;

  @Column(name = "address_line2")
  private String addressLine2;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "area_id")
  private Area area;

  @Column(nullable = false)
  private String city;

  @Column(name = "postal_code")
  private String postalCode;

  private BigDecimal latitude;

  private BigDecimal longitude;

  @Enumerated(EnumType.STRING)
  @Column(name = "contact_way", nullable = false)
  private ContactWay contactWay = ContactWay.message;

  @Column(nullable = false)
  private List<String> people = List.of();

  @Column(name = "on_the_way_at")
  private Instant onTheWayAt;

  @Column(name = "arrived_at")
  private Instant arrivedAt;

  @Column(name = "first_call_at")
  private Instant firstCallAt;

  @Column(name = "second_call_at")
  private Instant secondCallAt;

  @Column(name = "finished_at")
  private Instant finishedAt;

  /** Where the delivery man stood. */
  @Column(name = "finished_latitude")
  private BigDecimal finishedLatitude;

  @Column(name = "finished_longitude")
  private BigDecimal finishedLongitude;

  /** Who took the parcel at the door. */
  @Column(name = "received_by_name")
  private String receivedByName;

  /** Handed over for less than was due, without internet: why. */
  @Column(name = "less_paid_reason")
  private String lessPaidReason;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  private int version;

  /** Copies the address of a customer, as it is now. */
  public void goTo(Address address) {
    User customer = address.getUser();
    contactName = customer.getFullName();
    contactPhone = customer.getPhone();
    addressLine1 = address.getAddressLine1();
    addressLine2 = address.getAddressLine2();
    area = address.getArea();
    city = address.getCity();
    postalCode = address.getPostalCode();
    latitude = address.getLatitude();
    longitude = address.getLongitude();
    contactWay = address.getContactWay();
    people = List.copyOf(address.getPeople());
  }

  /** Two orders of one customer with one address: he stands there once. */
  public boolean isAtTheSameDoorAs(Stop other) {
    return order.getCustomer().getId().equals(other.order.getCustomer().getId()) && area.getId().equals(other.area.getId())
        && addressLine1.equals(other.addressLine1) && Objects.equals(addressLine2, other.addressLine2);
  }

  public void goToSamePlaceAs(Stop other) {
    contactName = other.contactName;
    contactPhone = other.contactPhone;
    addressLine1 = other.addressLine1;
    addressLine2 = other.addressLine2;
    area = other.area;
    city = other.city;
    postalCode = other.postalCode;
    latitude = other.latitude;
    longitude = other.longitude;
    contactWay = other.contactWay;
    people = List.copyOf(other.people);
  }
}
