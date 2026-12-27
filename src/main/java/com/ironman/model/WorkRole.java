package com.ironman.model;

import com.ironman.config.Right;
import com.ironman.config.WorkList;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** A role that somebody in the shop can have: one of the eight that come with the system, or one that the owner made. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "work_roles")
public class WorkRole {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  /** Empty for a role that the owner made. */
  @Enumerated(EnumType.STRING)
  @Column(updatable = false)
  private UserRole standard;

  /** Only for a role that the owner made. The others have their name on the pages, in both languages. */
  private String name;

  /** What the owner has ticked. Empty: as the system brings it, also what a later version adds. */
  @JdbcTypeCode(SqlTypes.ARRAY)
  @Enumerated(EnumType.STRING)
  @Column(columnDefinition = "text[]")
  private List<Right> rights;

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

  /** What is ticked. What it brings along comes from {@link WorkList#withWhatItBrings}. */
  public Set<Right> work() {
    return rights == null ? WorkList.standardOf(standard) : WorkList.known(rights);
  }

  /** How a request names it: "ironer", or the id of a role that the owner made. */
  public String key() {
    return standard == null ? id.toString() : standard.name();
  }

  /** For the history. */
  public String shownName() {
    return standard == null ? name : standard.name();
  }
}
