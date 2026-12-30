package com.ironman.dto.shop;

import com.ironman.model.Care;
import com.ironman.model.CheckResult;
import com.ironman.model.Finish;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
import com.ironman.model.PieceCheck;
import com.ironman.model.PieceMark;
import com.ironman.model.DoneWhenStopped;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalTime;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Stream;

/**
 * An order as the shop floor sees it: what has to be done, and by when. No customer, no address and no price.
 *
 * @param dueDay the parcel leaves on this day, not before {@code dueTime}
 * @param late   it should have been packed by now
 * @param sameDay it was collected today and shall go back today
 */
public record ShopOrderResponse(
    UUID orderId,
    String orderNumber,
    OrderStatus status,
    String bagNumber,
    int bagCount,
    LocalDate dueDay,
    LocalTime dueTime,
    boolean late,
    boolean sameDay,
    String specialInstructions,
    Stopped stopped,
    List<Part> parts
) {
  /** The customer cancels: count what is finished, wait for the yes, and pack everything as it is. */
  public enum Stopped {
    count, wait, pack;

    static Stopped of(LaundryOrder order) {
      return order.getStoppedAt() == null ? null : order.getStopAgreedAt() != null ? pack : order.getStopCountedAt() != null ? wait : count;
    }
  }

  /** What stands over a single piece. @param goesBack the customer has cancelled and said yes to the cost, so it only has to go home */
  public record Heading(UUID orderId, String orderNumber, OrderStatus status, LocalDate dueDay, LocalTime dueTime, boolean late, boolean goesBack,
                        List<String> ironers, int missing) {
    public static Heading from(LaundryOrder order) {
      Stop back = order.visit(StopKind.delivery);
      return new Heading(order.getId(), order.getOrderNumber(), order.getStatus(), back.getDay(), back.getWindow().getStartsAt(), isLate(order),
          order.getStopAgreedAt() != null && order.getStatus().compareTo(OrderStatus.delivered) < 0,
          order.getParts().stream().filter(part -> part.getStep() == PartStep.ironing && part.getIroner() != null).map(part -> part.getIroner().getFullName()).distinct().toList(),
          (int) order.getPieces().stream().filter(piece -> piece.getMark() == PieceMark.missing).count());
    }
  }

  /**
   * @param next    the step that comes now. Empty at the end, and while every piece waits for the customer
   * @param before  for a tap that was wrong
   * @param waiting there is a piece that needs the customer's yes
   * @param washedAt the washer has finished, and nobody irons it yet
   */
  public record Part(UUID id, PartKind kind, PartStep step, Instant since, PartStep next, PartStep before, boolean waiting, Instant washedAt,
                     UUID ironerId, String ironer, List<Line> lines) {
    static Part from(OrderPart part) {
      boolean waiting = part.piecesHere().stream().anyMatch(piece -> piece.getMark() == PieceMark.waiting);
      return new Part(part.getId(), part.getKind(), part.getStep(), part.getStepSince(), part.isHeldUp() ? null : part.nextStep(), part.stepBefore(),
          waiting, part.getWashedAt(), part.getIroner() == null ? null : part.getIroner().getId(), part.getIroner() == null ? null : part.getIroner().getFullName(),
          part.getOrder().getItems().stream().filter(item -> item.getPart().getId().equals(part.getId())).map(Line::from).filter(line -> !line.pieces().isEmpty()).toList());
    }
  }

  /**
   * @param cleaned         it is washed or dry cleaned. If not, the washer leaves it alone, though it lies with the others
   * @param ironed          the same for the ironer
   * @param canBeWashedOnly it is washed and ironed, so a cancelled order can stop in between
   */
  public record Line(UUID itemId, String clothing, String service, Finish finish, String notes, boolean cleaned, boolean ironed, boolean canBeWashedOnly, List<Piece> pieces) {
    static Line from(OrderItem item) {
      return new Line(item.getId(), item.getClothingType().getName(), item.getServiceCategory().getName(), item.getFinish(), item.getNotes(),
          item.getServiceCategory().isNeedsCleaning(), item.getServiceCategory().isNeedsIroning(),
          item.getPart().getKind() == PartKind.laundry && item.getServiceCategory().isNeedsCleaning() && item.getServiceCategory().isNeedsIroning(),
          item.getOrder().getPieces().stream()
              .filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark()))
              .sorted(Comparator.comparing(com.ironman.model.Piece::getTagNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                  .thenComparing(com.ironman.model.Piece::getCreatedAt).thenComparing(com.ironman.model.Piece::getId))
              .map(Piece::from)
              .toList());
    }
  }

  /**
   * Why the packer sent it back.
   *
   * @param paid whether the ironing before counts for the pay all the same, because it was not the ironer's fault. Empty: nobody had ironed it
   */
  public record SentBack(String reason, String by, Instant at, Boolean paid) {
    static SentBack from(PieceCheck check) {
      return new SentBack(check.getReason(), check.getCheckedBy().getFullName(), check.getCheckedAt(),
          check.getIroner() == null ? null : !Boolean.TRUE.equals(check.getIronerAtFault()));
    }
  }

  /**
   * @param tag        the number on the tag. Empty before the bag is opened
   * @param tooMuch    it was not in the count at the door, and the office asks the customer about it
   * @param arrived    it lies in front of the packer
   * @param later      it follows after the parcel
   * @param marks      what was seen on it, for example an old stain
   * @param seen       the same with the name and the time, for who asks about it
   * @param needsPhoto a photo is missing. Only a warning: a broken camera does not stop the shop
   * @param question   the newest one
   * @param fresh      what was written down in the last minutes, and can still be taken back
   * @param ironerId   and ironer: who ironed it, or shall do it. Empty for a piece that is not ironed
   */
  public record Piece(UUID id, Integer tag, PieceMark mark, boolean extra, boolean tooMuch, boolean arrived, boolean packed, boolean later, Care care,
                      List<String> marks, List<String> notes, List<Seen> seen, boolean needsPhoto, List<PhotoResponse> photos, QuestionResponse question,
                      SentBack sentBack, UUID ironerId, String ironer, DoneWhenStopped done, List<Fresh> fresh) {
    public static Piece from(com.ironman.model.Piece piece) {
      var ironer = piece.ironedBy();
      var last = piece.getAcceptedAt() != null ? null : piece.getChecks().stream().filter(check -> check.getStruckAt() == null).reduce((one, later) -> later)
          .filter(check -> check.getResult() == CheckResult.sent_back).orElse(null);
      return new Piece(piece.getId(), piece.getTagNumber(), piece.getMark(), piece.isExtra(), piece.isTooMuch(), piece.getArrivedAt() != null,
          piece.getAcceptedAt() != null, piece.isLate(), piece.care(), piece.getConditions().stream().flatMap(condition -> condition.getMarks().stream()).distinct().toList(),
          piece.getConditions().stream().map(condition -> condition.getNote()).filter(Objects::nonNull).toList(),
          piece.getConditions().stream().map(one -> new Seen(one.getMarks(), one.getCare(), one.getNote(), one.getRecordedBy().getFullName(), one.getRecordedAt())).toList(), piece.needsPhoto(),
          piece.getPhotos().stream().map(photo -> PhotoResponse.from(photo, true)).toList(),
          piece.getQuestions().stream().reduce((one, later) -> later).map(QuestionResponse::from).orElse(null), last == null ? null : SentBack.from(last),
          ironer == null ? null : ironer.getId(), ironer == null ? null : ironer.getFullName(), piece.getDoneWhenStopped(), Fresh.of(piece));
    }
  }

  /** What one person has written down about a piece. */
  public record Seen(List<String> marks, Care care, String note, String by, Instant at) {}

  /** So long a wrong mark or photo can be taken back by whoever made it. */
  public static final Duration WRONG_MARK = Duration.ofMinutes(30);

  /** @param marks empty for a photo */
  public record Fresh(UUID id, boolean photo, List<String> marks, Care care, String note, UUID by, Instant until) {
    static List<Fresh> of(com.ironman.model.Piece piece) {
      Instant since = Instant.now().minus(WRONG_MARK);
      return Stream.concat(
          piece.getConditions().stream().filter(one -> one.getSavedAt().isAfter(since))
              .map(one -> new Fresh(one.getId(), false, one.getMarks(), one.getCare(), one.getNote(), one.getRecordedBy().getId(), one.getSavedAt().plus(WRONG_MARK))),
          piece.getPhotos().stream().filter(one -> one.getSavedAt().isAfter(since))
              .map(one -> new Fresh(one.getId(), true, List.of(), null, null, one.getTakenBy().getId(), one.getSavedAt().plus(WRONG_MARK)))).toList();
    }
  }

  /** The washing and the dry cleaning of one order can lie with two ironers. Each sees only what is theirs. */
  public ShopOrderResponse onlyIronedBy(UUID ironer) {
    return new ShopOrderResponse(orderId, orderNumber, status, bagNumber, bagCount, dueDay, dueTime, late, sameDay, specialInstructions, stopped,
        parts.stream().filter(part -> ironer.equals(part.ironerId())).toList());
  }

  private static boolean isLate(LaundryOrder order) {
    return order.serviceIsNotFinished() && Instant.now().isAfter(order.dueAt());
  }

  public static ShopOrderResponse from(LaundryOrder order) {
    Stop back = order.visit(StopKind.delivery);
    return new ShopOrderResponse(order.getId(), order.getOrderNumber(), order.getStatus(), order.getBagNumber(), order.getBagCount(),
        back.getDay(), back.getWindow().getStartsAt(), isLate(order), order.sameDayIsOpen(),
        order.getSpecialInstructions(), Stopped.of(order), order.getParts().stream().map(Part::from).filter(part -> !part.lines().isEmpty()).toList());
  }
}
