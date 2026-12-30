package com.ironman.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.IdClass;
import jakarta.persistence.Table;
import java.io.Serializable;
import java.time.Instant;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** One word of a list that the office keeps: the kinds of expenses, and what can be seen on a piece. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@IdClass(ListWord.Key.class)
@Table(name = "list_words")
public class ListWord {
  /** Kinds of expenses. */
  public static final String EXPENSE = "expense";
  /** What can be seen on a piece. */
  public static final String MARK = "mark";

  /** "Something else" among them. It says something only with a note. */
  public static final String OTHER_MARK = "other";

  public record Key(String list, String code) implements Serializable {}

  @Id
  private String list;

  @Id
  private String code;

  @Column(nullable = false)
  private String name;

  @Column(name = "name_bn", nullable = false)
  private String nameBn;

  /** The system uses it itself. It can get another name, but it cannot be switched off. */
  @Column(name = "is_fixed", nullable = false, updatable = false)
  private boolean fixed;

  /** Off: nobody can choose it any more. What was written down with it keeps it. */
  @Column(name = "is_active", nullable = false)
  private boolean active = true;

  @Column(name = "display_order", nullable = false)
  private int displayOrder;

  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt = Instant.now();

  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt = Instant.now();
}
