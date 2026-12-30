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
import java.time.Instant;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.Getter;
import lombok.NoArgsConstructor;
import lombok.Setter;

/** The washing and ironing of an order, or its dry cleaning. The two move on their own. */
@Getter
@Setter
@NoArgsConstructor
@Entity
@Table(name = "order_parts")
public class OrderPart {
  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @ManyToOne(fetch = FetchType.LAZY, optional = false)
  @JoinColumn(name = "order_id")
  private LaundryOrder order;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PartKind kind;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private PartStep step = PartStep.waiting;

  /** Who has it, or had it last. */
  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "ironer_id")
  private User ironer;

  @Column(name = "step_since", nullable = false)
  private Instant stepSince = Instant.now();

  /** The washer says that it is clean. Now the shift lead gives it to an ironer. */
  @Column(name = "washed_at")
  private Instant washedAt;

  @ManyToOne(fetch = FetchType.LAZY)
  @JoinColumn(name = "washed_by")
  private User washedBy;

  @Version
  private int version;

  /** Without the ones that are missing. */
  public List<Piece> piecesHere() {
    return order.getPieces().stream().filter(piece -> piece.isHere() && piece.getItem().getPart().getId().equals(id)).toList();
  }

  /** Nobody has begun: it lies sorted, or there is nothing in it. */
  public boolean isBeforeWork() {
    return step.compareTo(PartStep.sorted) <= 0 || step == PartStep.ready && piecesHere().isEmpty();
  }

  /** Those that go the same way. The others wait for an answer, come back from the packer, or were promised for later. */
  public List<Piece> piecesTogether() {
    return piecesHere().stream().filter(piece -> !piece.isAside() && !piece.isLate()).toList();
  }

  /** So many of them are ironed. The others only lie with them: they are washed only, may not be ironed, or go back untouched. */
  public int piecesToIron() {
    return (int) piecesTogether().stream().filter(Piece::needsIroning).count();
  }

  /** There is nothing to do yet: the pieces wait for the customer's answer, and what does not wait goes back untouched. */
  public boolean isHeldUp() {
    List<Piece> here = piecesHere();
    List<Piece> together = piecesTogether();
    return together.isEmpty() ? !here.isEmpty()
        : together.stream().allMatch(piece -> piece.getMark() == PieceMark.refused) && here.stream().anyMatch(piece -> piece.getMark() == PieceMark.waiting);
  }

  /** For the washer: it is to be washed, or it is in the machine. */
  public boolean isInTheWash() {
    return kind == PartKind.laundry && washedAt == null && !isHeldUp()
        && (step == PartStep.cleaning || step == PartStep.sorted && nextStep() == PartStep.cleaning);
  }

  /** The step after this one that the services need. Shirts that are only ironed are not washed. */
  public PartStep nextStep() {
    return Arrays.stream(PartStep.values()).filter(next -> next.compareTo(step) > 0 && needs(next)).findFirst().orElse(null);
  }

  public PartStep stepBefore() {
    return Arrays.stream(PartStep.values()).filter(before -> before.compareTo(step) < 0 && needs(before))
        .reduce((one, later) -> later).orElse(null);
  }

  private boolean needs(PartStep one) {
    return switch (one) {
      case waiting, sorted, final_check, ready -> true;
      case cleaning -> services().anyMatch(ServiceCategory::isNeedsCleaning);
      case ironing -> services().anyMatch(ServiceCategory::isNeedsIroning);
    };
  }

  /** A piece that goes back untouched needs no work. */
  private Stream<ServiceCategory> services() {
    return (isHeldUp() ? piecesHere() : piecesTogether()).stream().filter(piece -> piece.getMark() != PieceMark.refused).map(piece -> piece.getItem().getServiceCategory());
  }
}
