package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.claim.CreateIssueRequest;
import com.ironman.dto.claim.IssueResponse;
import com.ironman.dto.claim.SolutionRequest;
import com.ironman.dto.claim.WorthRequest;
import com.ironman.model.ClaimSolution;
import com.ironman.model.IssueQuestion;
import com.ironman.model.IssueStatus;
import com.ironman.model.IssueType;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderIssue;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartStep;
import com.ironman.model.Photo;
import com.ironman.model.PhotoPurpose;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.IssueQuestionRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderIssueRepository;
import com.ironman.repository.PhotoRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** Something is damaged, missing or wrong. The operations admin proposes, the owner decides, and the customer gets the answer in writing. */
@Service
@RequiredArgsConstructor
public class IssueService {
  private static final EnumSet<IssueStatus> OPEN = EnumSet.of(IssueStatus.open, IssueStatus.in_review);
  private static final int DAYS_SHOWN = 60;
  private static final int MOST_PHOTOS = 6;

  private final PrincipalService principalService;
  private final OrderIssueRepository issueRepository;
  private final LaundryOrderRepository orderRepository;
  private final IssueQuestionRepository questionRepository;
  private final PhotoRepository photoRepository;
  private final PhotoStore photoStore;
  private final OrderAccess orderAccess;
  private final OrderSteps orderSteps;
  private final StopService stopService;
  private final PieceBill pieceBill;
  private final CreditService creditService;
  private final SettingsService settingsService;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  // ── The customer ─────────────────────────────────────────────────────────────

  /** Within the hours of the settings after the delivery. After that the customer calls, and the office writes it down. */
  @Transactional
  public IssueResponse create(UUID orderId, CreateIssueRequest request) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    User me = principalService.currentUser();
    Instant until = order.canBeReportedUntil();
    if (until == null) {
      throw new BadRequestException("You can report something after the clothes are back.");
    }
    if (me.getRole() == UserRole.customer && Instant.now().isAfter(until)) {
      String phone = settingsService.numbers().getShopPhone();
      throw new BadRequestException("A report is possible for " + order.getSettings().getClaimHours() + " hours after the delivery. "
          + (phone == null ? "Please call us." : "Please call us: " + phone + "."));
    }
    if (request.itemId() == null && EnumSet.of(IssueType.damage, IssueType.missing, IssueType.wrong_item).contains(request.type())) {
      throw new BadRequestException("Which piece is it? Please choose it.");
    }
    var issue = new OrderIssue();
    issue.setOrder(order);
    issue.setType(request.type());
    issue.setReportedBy(me);
    issue.setDescription(request.description().trim());
    issue.setCustomerPrice(request.customerPrice());
    issue.setPieceAgeMonths(request.ageMonths());
    if (request.itemId() != null) {
      about(issue, pieceOf(order, request.itemId()));
    }
    issue.setAnswerDueAt(issue.getCreatedAt().plus(answerWithin(order)));
    issueRepository.saveAndFlush(issue);
    orderSteps.event(order, "reported", issue.getPiece() == null ? null : PieceService.nameOf(issue.getPiece().getItem()), me);
    notificationService.notifyAdmins(MessageKind.complaint, order, issue.getId(), "Report: " + order.getOrderNumber(),
        nameOf(issue) + ": " + Bangla.typed(issue.getDescription()) + ". The answer has to be written until " + ShopTime.textWithTime(issue.getAnswerDueAt()) + ".");
    if (me.getRole() != UserRole.customer) {
      notificationService.notifyUser(order.getCustomer(), MessageKind.complaint, order, issue.getId(), "Your report: " + order.getOrderNumber(),
          "We have written it down: " + Bangla.typed(issue.getDescription()) + ". You get our answer in writing within " + hours(order.getSettings().getAnswerHours()) + ".");
    }
    return shown(issue);
  }

  /** All pieces of a line look the same to the system. It takes one about which nobody has reported anything yet. */
  private Piece pieceOf(LaundryOrder order, UUID itemId) {
    List<Piece> pieces = order.getPieces().stream().filter(piece -> piece.getItem().getId().equals(itemId) && piece.getDeliveryStop() != null)
        .sorted(Comparator.comparing(Piece::getCreatedAt).thenComparing(Piece::getId)).toList();
    if (pieces.isEmpty()) {
      throw new BadRequestException("This piece is not back with you yet.");
    }
    return pieces.stream().filter(piece -> issueRepository.findFirstByPieceIdOrderByCreatedAtDesc(piece.getId()).filter(before -> before.getWithdrawnAt() == null).isEmpty())
        .findFirst().orElseThrow(() -> new BadRequestException("You have reported this already. Below the report stands our answer, or the day until which you get it."));
  }

  private static Duration answerWithin(LaundryOrder order) {
    return Duration.ofHours(order.getSettings().getAnswerHours());
  }

  private static String hours(int hours) {
    return hours + (hours == 1 ? " hour" : " hours");
  }

  private static void about(OrderIssue issue, Piece piece) {
    issue.setPiece(piece);
    issue.setLimitAmount(piece.getItem().getUnitPrice().multiply(BigDecimal.valueOf(piece.getOrder().getSettings().getLossFactor())));
  }

  /** Without these two nobody can say what the piece is worth today. */
  @Transactional
  public IssueResponse tellWorth(UUID id, WorthRequest request) {
    OrderIssue issue = lock(id);
    mustBeOpen(issue);
    issue.setCustomerPrice(request.customerPrice());
    issue.setPieceAgeMonths(request.ageMonths());
    issueRepository.flush();
    return shown(issue);
  }

  @Transactional
  public IssueResponse addPhoto(UUID id, byte[] file) {
    byte[] jpeg = PhotoFile.cleaned(file);
    OrderIssue issue = lock(id);
    mustBeOpen(issue);
    if (photoRepository.countByIssueId(id) >= MOST_PHOTOS) {
      throw new BadRequestException(MOST_PHOTOS + " photos are enough. Please call us if you want to show more.");
    }
    var photo = new Photo();
    photo.setOrder(issue.getOrder());
    photo.setIssueId(id);
    photo.setPurpose(PhotoPurpose.claim);
    photo.setTakenBy(principalService.currentUser());
    photo.setTakenAt(Instant.now());
    photo.setStoragePath("orders/" + issue.getOrder().getId() + "/" + UUID.randomUUID() + ".jpg");
    photoStore.save(photo.getStoragePath(), jpeg);
    photoRepository.saveAndFlush(photo);
    return shown(issue);
  }

  /** By the customer, or by the office for somebody who calls. */
  @Transactional
  public IssueResponse answer(UUID id, String words) {
    OrderIssue issue = lock(id);
    mustBeOpen(issue);
    IssueQuestion question = questionRepository.findByIssueIdAndAnswerIsNull(id).orElseThrow(() -> new BadRequestException("This question has an answer already."));
    question.answered(words.trim(), principalService.currentUser());
    questionRepository.saveAndFlush(question);
    LaundryOrder order = issue.getOrder();
    notificationService.notifyAdmins(MessageKind.complaint, order, question.getId(), "The customer has answered: " + order.getOrderNumber(),
        nameOf(issue) + ": " + Bangla.typed(question.getAnswer()));
    return shown(issue);
  }

  @Transactional(readOnly = true)
  public List<IssueResponse> forOrder(UUID orderId) {
    return issueRepository.findByOrderIdOrderByCreatedAtDesc(orderAccess.load(orderId).getId()).stream().map(this::shown).toList();
  }

  @Transactional(readOnly = true)
  public List<IssueResponse> mine() {
    return issueRepository.findOfCustomer(principalService.currentUser().getId()).stream().map(this::shown).toList();
  }

  // ── The office ───────────────────────────────────────────────────────────────

  /** Everything that is open, and the answers of the last weeks. */
  @Transactional(readOnly = true)
  public List<IssueResponse> all() {
    return issueRepository.findOpenOrSince(OPEN, ShopTime.startOf(ShopTime.today().minusDays(DAYS_SHOWN))).stream().map(this::shown).toList();
  }

  @Transactional(readOnly = true)
  public List<IssueResponse> open() {
    return issueRepository.findOpenOrSince(OPEN, Instant.now().plus(Duration.ofDays(1))).stream().map(this::shown).toList();
  }

  /** A photo, the price, or whether it is the same piece. The day of our answer stays. One question at a time, because each of them is an SMS. */
  @Transactional
  public IssueResponse ask(UUID id, String words) {
    OrderIssue issue = lock(id);
    mustBeOpen(issue);
    if (questionRepository.findByIssueIdAndAnswerIsNull(id).isPresent()) {
      throw new BadRequestException("The customer has not answered the last question yet. Please call.");
    }
    var question = questionRepository.saveAndFlush(new IssueQuestion(issue, words.trim(), principalService.currentUser()));
    LaundryOrder order = issue.getOrder();
    notificationService.notifyUser(order.getCustomer(), MessageKind.question, order, question.getId(), "A question about your report: " + order.getOrderNumber(),
        nameOf(issue) + ": " + Bangla.typed(question.getQuestion()) + ". Please answer on the page of the order, or call us.");
    return shown(issue);
  }

  /** With the draft of the answer. The owner decides. */
  @Transactional
  public IssueResponse propose(UUID id, SolutionRequest request) {
    OrderIssue issue = lock(id);
    mustBeOpen(issue);
    check(issue, request);
    issue.setProposedSolution(request.solution());
    issue.setProposedAmount(request.amount());
    issue.setProposedBy(principalService.currentUser());
    issue.setProposedAt(Instant.now());
    issue.setResolutionNotes(request.answer().trim());
    issue.setStatus(IssueStatus.in_review);
    issueRepository.flush();
    notificationService.notifyOwner(MessageKind.decide, issue.getOrder(), null, "To decide: " + issue.getOrder().getOrderNumber(),
        nameOf(issue) + ": " + issue.getProposedBy().getFullName() + " proposes " + text(request.solution(), request.amount()) + ".");
    return shown(issue);
  }

  /** Only the owner. The answer goes to the customer at once, and stays as it is. */
  @Transactional
  public IssueResponse decide(UUID id, SolutionRequest request) {
    OrderIssue issue = lock(id);
    mustBeOpen(issue);
    check(issue, request);
    LaundryOrder order = issue.getOrder();
    Piece piece = issue.getPiece();
    issue.decide(request.solution(), request.amount(), request.answer().trim(), principalService.currentUser());
    issueRepository.flush();
    boolean freeOfCharge = request.solution() == ClaimSolution.money && piece.getPrice().signum() > 0;
    if (freeOfCharge) {
      String why = "The shop pays for this piece, so the work costs nothing";
      historyService.orderChanged(order.getId(), "piece", piece.getId(), "price", piece.getPrice(), 0, why);
      pieceBill.free(piece, piece.getMark(), why);
    }
    if (request.solution() == ClaimSolution.exchange) {
      creditService.giveForMistake(order, piece.getItem().getUnitPrice(), "We mixed up a piece: " + PieceService.nameOf(piece.getItem()));
    }
    notificationService.notifyUser(order.getCustomer(), MessageKind.answer, order, issue.getId(), "Our answer: " + order.getOrderNumber(),
        Bangla.typed(issue.getResolutionNotes()) + "." + (issue.isToPay() ? " You get " + MoneyService.text(issue.getDecidedAmount())
            + (freeOfCharge ? ", and the work on this piece costs nothing." : ".") : ""));
    if (issue.isToPay()) {
      notificationService.notifyAccounts(MessageKind.give_back, order, issue.getId(), "To pay: " + order.getOrderNumber(),
          MoneyService.text(issue.getDecidedAmount()) + " for " + nameOf(issue) + ", decided by " + issue.getResolvedBy().getFullName() + ".");
    }
    return shown(issue);
  }

  private static void check(OrderIssue issue, SolutionRequest request) {
    if (request.solution() != ClaimSolution.money) {
      if (request.amount() != null) {
        throw new BadRequestException("Only with money there is an amount.");
      }
      if (request.solution() == ClaimSolution.exchange && issue.getPiece() == null) {
        throw new BadRequestException("Only a piece can be exchanged.");
      }
      return;
    }
    if (issue.getPiece() == null) {
      throw new BadRequestException("This report is not about one piece, so there is nothing to pay for. A gift for a mistake is a credit.");
    }
    if (request.amount() == null) {
      throw new BadRequestException("How much? Please type the amount.");
    }
    if (request.amount().compareTo(issue.getLimitAmount()) > 0) {
      throw new BadRequestException("At most " + MoneyService.text(issue.getLimitAmount()) + " for this piece. That is the rule the customer has seen at the booking.");
    }
  }

  /** The piece turned up, and nothing was paid yet. */
  @Transactional
  public IssueResponse withdraw(UUID id, String reason) {
    OrderIssue issue = lock(id);
    if (issue.isOpen() || issue.getWithdrawnAt() != null) {
      throw new BadRequestException(issue.isOpen() ? "This is not decided yet." : "This is taken back already.");
    }
    withdraw(issue, reason.trim());
    return shown(issue);
  }

  private void withdraw(OrderIssue issue, String reason) {
    if (issueRepository.sumPaid(issue.getId()).signum() > 0) {
      throw new BadRequestException("The customer has got the money already, so the answer stays.");
    }
    issue.withdraw(principalService.currentUser(), reason);
    issueRepository.flush();
    notificationService.notifyUser(issue.getOrder().getCustomer(), MessageKind.answer, issue.getOrder(), null, "News about " + issue.getOrder().getOrderNumber(),
        "Our answer about " + nameOf(issue) + " does not count any more: " + Bangla.typed(reason));
  }

  // ── Pieces that nobody finds ─────────────────────────────────────────────────

  /** After the hours of the settings it counts as lost. The shop pays, and does not wait for a report. */
  @Transactional(propagation = Propagation.MANDATORY)
  void countsAsLost(Piece piece) {
    LaundryOrder order = piece.getOrder();
    String name = PieceService.nameOf(piece.getItem());
    boolean nothingIsLeft = order.getPieces().stream().noneMatch(one -> one.isHere() || one != piece && one.getMark() == PieceMark.missing);
    if (nothingIsLeft) {
      order.getStops().stream().filter(stop -> StopState.NOT_FINISHED.contains(stop.getState())).forEach(stop -> {
        stopService.tellAboutCancelledVisit(stop);
        stop.setState(StopState.cancelled);
        order.setExtraTripCharge(order.getExtraTripCharge().subtract(stop.getCharge()));
      });
    }
    pieceBill.free(piece, PieceMark.lost, "Nobody found it for " + hours(order.getSettings().getSearchHours()));
    var issue = new OrderIssue();
    issue.setOrder(order);
    issue.setType(IssueType.missing);
    issue.setDescription("Nobody found it for " + hours(order.getSettings().getSearchHours()) + ". It counts as lost");
    about(issue, piece);
    issue.setAnswerDueAt(issue.getCreatedAt().plus(answerWithin(order)));
    issueRepository.saveAndFlush(issue);
    OrderPart part = piece.getItem().getPart();
    if (nothingIsLeft) {
      orderSteps.nothingLeft(order);
    } else if (part.getStep() != PartStep.ready && part.piecesHere().isEmpty() && order.getPieces().stream().noneMatch(one -> one.getMark() == PieceMark.missing)) {
      // Nobody has anything of this part in the hands, so nobody could move it on
      orderSteps.part(part, PartStep.ready, null);
      if (order.getStatus() == OrderStatus.ready) {
        notificationService.notifyAdmins(MessageKind.ready, order, null, "Ready: " + order.getOrderNumber(), "Return: " + StopService.visitText(order.visit(StopKind.delivery)) + ".");
        stopService.showInOrder(order.visit(StopKind.delivery), null);
      }
    }
    notificationService.notifyUser(order.getCustomer(), MessageKind.answer, order, piece.getId(), "We are sorry: " + order.getOrderNumber(),
        "We could not find " + name + ". The work on it costs nothing, and we pay for the piece, up to " + MoneyService.text(issue.getLimitAmount())
            + ". Please write on the page of the order what it cost and how old it is. You get our answer within " + hours(order.getSettings().getAnswerHours()) + ".");
    notificationService.notifyAdmins(MessageKind.complaint, order, issue.getId(), "Lost: " + order.getOrderNumber(),
        name + (piece.getLastPerson() == null ? "" : ", last with " + piece.getLastPerson().getFullName()) + ". Please propose what we pay, at most "
            + MoneyService.text(issue.getLimitAmount()) + ".");
  }

  /** It was lost, and here it is. It comes back without a charge, and the shop does not pay for it any more. */
  @Transactional(propagation = Propagation.MANDATORY)
  void isFoundAgain(Piece piece) {
    issueRepository.findFirstByPieceIdOrderByCreatedAtDesc(piece.getId()).filter(issue -> issue.getWithdrawnAt() == null).ifPresent(issue -> {
      if (issue.isOpen()) {
        issue.decide(ClaimSolution.nothing, null, "We have found it. It comes back to you, and the work on it costs nothing.", principalService.currentUser());
        issueRepository.flush();
      } else {
        withdraw(issue, "We have found it, and it comes back to you. The work on it costs nothing.");
      }
    });
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private OrderIssue lock(UUID id) {
    UUID order = issueRepository.findOrderOf(id).orElseThrow(IssueService::notFound);
    orderAccess.loadForUpdate(order);
    return issueRepository.findById(id).orElseThrow(IssueService::notFound);
  }

  private static void mustBeOpen(OrderIssue issue) {
    if (!issue.isOpen()) {
      throw new BadRequestException("This is answered already.");
    }
  }

  IssueResponse shown(OrderIssue issue) {
    boolean forOffice = principalService.may(Right.SEE_ALL_ORDERS);
    return IssueResponse.from(issue, photoRepository.findByIssueIdOrderByTakenAt(issue.getId()), questionRepository.findByIssueIdOrderByAskedAt(issue.getId()), issue.isToPay() ? issueRepository.sumPaid(issue.getId()) : null, forOffice);
  }

  static String nameOf(OrderIssue issue) {
    return issue.getPiece() == null ? "the order" : PieceService.nameOf(issue.getPiece().getItem());
  }

  private static String text(ClaimSolution solution, BigDecimal amount) {
    return switch (solution) {
      case money -> MoneyService.text(amount);
      case repair -> "a repair";
      case replacement -> "a new piece";
      case exchange -> "to exchange it";
      case nothing -> "to say no";
    };
  }

  private static NotFoundException notFound() {
    return new NotFoundException("Report not found");
  }
}
