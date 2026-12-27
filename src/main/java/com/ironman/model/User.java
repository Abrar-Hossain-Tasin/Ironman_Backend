package com.ironman.model;

import com.ironman.config.Right;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.JoinColumn;
import jakarta.persistence.JoinTable;
import jakarta.persistence.ManyToMany;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A person who signs in, or whose name is needed. Customers always have a phone number, staff that or an e-mail address. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "users")
public class User {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "full_name", nullable = false)
  private String fullName;

  /** Always +8801…, see {@link com.ironman.service.PhoneNumbers}. */
  private String phone;

  @Column(name = "phone_verified", nullable = false)
  private boolean phoneVerified;

  /** Always in small letters. */
  private String email;

  @Column(name = "email_verified", nullable = false)
  private boolean emailVerified;

  /** Empty for a washer without a screen, and for a customer whom the office added on the phone. */
  @Column(name = "password_hash")
  private String passwordHash;

  /** Typed by the office, so somebody else knows it. The pages ask the person to choose an own one. */
  @Column(name = "password_from_office", nullable = false)
  private boolean passwordFromOffice;

  /** The first role. What the person may do comes from all of them, see {@link com.ironman.service.RightsService}. */
  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private UserRole role = UserRole.customer;

  @ManyToMany
  @JoinTable(name = "user_roles", joinColumns = @JoinColumn(name = "user_id"), inverseJoinColumns = @JoinColumn(name = "role_id"))
  private Set<WorkRole> moreRoles = new HashSet<>();

  /** Work for this one person, beside the roles. */
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Enumerated(EnumType.STRING)
  @Column(name = "extra_rights", nullable = false, columnDefinition = "text[]")
  private List<Right> extraRights = List.of();

  /** bn or en. */
  @Column(nullable = false)
  private String language = "bn";

  @Column(name = "profile_picture_url")
  private String profilePictureUrl;

  /** Asked on every request, so switching off works at once. */
  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "created_by")
  private UUID createdBy;

  @Column(name = "created_at", nullable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();

  @Version
  private int version;
}
