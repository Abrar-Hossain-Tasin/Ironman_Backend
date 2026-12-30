package com.ironman.dto.claim;

import com.ironman.dto.shop.PhotoResponse;
import com.ironman.dto.shop.PieceNoteResponse;
import com.ironman.model.ClaimSolution;
import com.ironman.model.IssueQuestion;
import com.ironman.model.IssueStatus;
import com.ironman.model.IssueType;
import com.ironman.model.OrderIssue;
import com.ironman.model.Photo;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.model.User;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * A report about an order, with its answer.
 *
 * @param reportedBy   empty: nobody found the piece for 48 hours, so it counts as lost
 * @param itemId       the line of the order with this piece
 * @param piece        "Suit, Dry Clean", if it is about one piece
 * @param limit        the most that is paid for this piece
 * @param work         the price of the work, which comes back on top
 * @param answer       the written answer. Only after the decision
 * @param paid         of the amount that the owner has decided
 * @param withdrawn    why the decision does not count any more, for example because the piece was found
 * @param questions    what the office has asked about it, the first one first
 * @param office       only for the office
 */
public record IssueResponse(UUID id, UUID orderId, String orderNumber, String reportedBy, IssueType type, UUID itemId, String piece, String description, List<PhotoResponse> photos,
                            IssueStatus status, BigDecimal limit, BigDecimal work, BigDecimal customerPrice, Integer ageMonths, Instant createdAt, Instant answerDueAt,
                            ClaimSolution solution, BigDecimal amount, String answer, Instant answeredAt, BigDecimal paid, String withdrawn,
                            List<Question> questions, Office office) {

  /** @param askedBy only for the office */
  public record Question(UUID id, String question, String askedBy, Instant askedAt, String answer, Instant answeredAt) {}

  /**
   * @param pieces every piece of this line: the photos and marks from before the work, and who had it. Which one of five shirts it is, only the customer knows
   */
  public record Office(String customer, String phone, Instant deliveredAt, String answeredBy, ClaimSolution proposal, BigDecimal proposedAmount, String proposedAnswer,
                       String proposedBy, Instant proposedAt, List<OnePiece> pieces) {}

  /** @param people who had it in the hands, with what they did */
  public record OnePiece(PieceNoteResponse note, boolean lost, List<Person> people) {}

  public record Person(UUID id, String name, String what) {}

  public static IssueResponse from(OrderIssue issue, List<Photo> photos, List<IssueQuestion> questions, BigDecimal paid, boolean forOffice) {
    Piece piece = issue.getPiece();
    return new IssueResponse(issue.getId(), issue.getOrder().getId(), issue.getOrder().getOrderNumber(), name(issue.getReportedBy()), issue.getType(),
        piece == null ? null : piece.getItem().getId(),
        piece == null ? null : piece.getItem().getClothingType().getName() + ", " + piece.getItem().getServiceCategory().getName(),
        issue.getDescription(), photos.stream().map(photo -> PhotoResponse.from(photo, forOffice)).toList(), issue.getStatus(), issue.getLimitAmount(),
        piece == null ? null : piece.getItem().getUnitPrice(), issue.getCustomerPrice(), issue.getPieceAgeMonths(), issue.getCreatedAt(), issue.getAnswerDueAt(),
        issue.getSolution(), issue.getDecidedAmount(), issue.isOpen() ? null : issue.getResolutionNotes(), issue.getResolvedAt(), paid, issue.getWithdrawnReason(),
        questions.stream().map(one -> new Question(one.getId(), one.getQuestion(), forOffice ? name(one.getAskedBy()) : null, one.getAskedAt(), one.getAnswer(), one.getAnsweredAt())).toList(),
        forOffice ? office(issue) : null);
  }

  private static Office office(OrderIssue issue) {
    var order = issue.getOrder();
    List<OnePiece> pieces = issue.getPiece() == null ? List.of() : order.getPieces().stream()
        .filter(piece -> piece.isOf(issue.getPiece().getItem()) && !PieceMark.NEVER_HERE.contains(piece.getMark()))
        .filter(piece -> issue.getReportedBy() != null || piece.getId().equals(issue.getPiece().getId()))
        .map(piece -> new OnePiece(PieceNoteResponse.from(piece, true), piece.getMark() == PieceMark.lost, people(piece))).toList();
    return new Office(order.getCustomer().getFullName(), order.getCustomer().getPhone(), order.getDeliveredAt(), name(issue.getResolvedBy()), issue.getProposedSolution(),
        issue.getProposedAmount(), issue.isOpen() ? issue.getResolutionNotes() : null, name(issue.getProposedBy()), issue.getProposedAt(), pieces);
  }

  private static List<Person> people(Piece piece) {
    var people = new ArrayList<Person>();
    add(people, piece.ironedBy(), "ironed it");
    add(people, piece.getAcceptedBy(), "checked and packed it");
    add(people, piece.getLastPerson(), "had it last");
    return people;
  }

  private static void add(List<Person> people, User user, String what) {
    if (user != null) {
      people.add(new Person(user.getId(), user.getFullName(), what));
    }
  }

  private static String name(User user) {
    return user == null ? null : user.getFullName();
  }
}
