package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The name and the look of the shop. There is only one row, and what is empty in it is shown as the system brings it. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "shop_identity")
public class ShopIdentity {
  public static final int ONLY = 1;

  @Id
  private int id = ONLY;

  private String name;

  @Column(name = "name_bn")
  private String nameBn;

  private String tagline;

  @Column(name = "tagline_bn")
  private String taglineBn;

  private String address;

  @Column(name = "address_bn")
  private String addressBn;

  /** Stands in every new address of a customer. */
  private String city;

  @Column(name = "city_bn")
  private String cityBn;

  /** The dark one, for large areas. */
  @Column(name = "main_color")
  private String mainColor;

  /** For buttons and small signs. */
  @Column(name = "accent_color")
  private String accentColor;

  @Column(name = "logo_id")
  private UUID logoId;

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Version
  private int version;
}
