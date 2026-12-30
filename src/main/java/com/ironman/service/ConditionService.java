package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.shop.ConditionRequest;
import com.ironman.dto.shop.FindingRequest;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.model.FindingDecision;
import com.ironman.model.LaundryOrder;
import com.ironman.model.ListWord;
import com.ironman.model.MessageKind;
import com.ironman.model.PartStep;
import com.ironman.model.Photo;
import com.ironman.model.PhotoPurpose;
import com.ironman.model.Piece;
import com.ironman.model.PieceCondition;
import com.ironman.model.PieceMark;
import com.ironman.model.PieceQuestion;
import com.ironman.model.StainAnswer;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.FindingDecisionRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PhotoRepository;
import com.ironman.repository.PieceConditionRepository;
import com.ironman.repository.PieceQuestionRepository;
import com.ironman.repository.PieceRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

/** How a piece looked before the work, photos of it, and what the customer says about a risky stain. */
@Slf4j
@Service
@RequiredArgsConstructor
public class ConditionService {
  /** A photo can wait on a phone. An older one is a mistake of its clock. */
  private static final Duration OLDEST_PHOTO = Duration.ofHours(24);
  /** Who only irons looks after the own pieces. With one of these it can be any piece. */
  private static final Set<Right> OTHER_WORK_WITH_PIECES = Set.of(Right.LEAD_SHOP, Right.CONDITION, Right.PACK, Right.WASH);

  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final PieceRepository pieceRepository;
  private final PieceConditionRepository conditionRepository;
  private final PieceQuestionRepository questionRepository;
  private final FindingDecisionRepository findingRepository;
  private final PhotoRepository photoRepository;
  private final PhotoStore photoStore;
  private final OrderAccess orderAccess;
  private final CouponService couponService;
  private final MoneyService moneyService;
  private final HistoryService historyService;
  private final ListService listService;
  private final NotificationService notificationService;
  private final OrderSteps orderSteps;
  private final TransactionTemplate transaction;

  // ── What somebody sees ───────────────────────────────────────────────────────

  /** Before the work it is proof of what was old. Later it is written down as found during the work, and the office hears it. */
  @Transactional
  public ShopOrderResponse record(UUID id, ConditionRequest request) {
    Piece piece = lockPiece(id);
    User me = mayLookAt(piece);
    var condition = new PieceCondition();
    condition.setPiece(piece);
    var marks = listService.chosen(ListWord.MARK, request.marks() == null ? Set.of() : request.marks());
    condition.setMarks(marks.stream().map(ListWord::getCode).toList());
    condition.setMarkNames(marks.isEmpty() ? null : String.join(", ", marks.stream().map(ListWord::getName).toList()));
    condition.setCare(request.care());
    condition.setNote(request.note() == null || request.note().isBlank() ? null : request.note().trim());
    condition.setFoundInWork(!isBeforeWork(piece));
    condition.setRecordedBy(me);
    if (condition.getMarks().isEmpty() && condition.getCare() == null && condition.getNote() == null) {
      throw new BadRequestException("Please choose what you see.");
    }
    if (condition.getMarks().contains(ListWord.OTHER_MARK) && condition.getNote() == null) {
      throw new BadRequestException("“Something else” alone tells nobody anything. Please write what you see.");
    }
    piece.getConditions().add(conditionRepository.save(condition));
    if (condition.isFoundInWork() && condition.saysWhat()) {
      String what = condition.getMarkNames() == null ? "" : condition.getMarkNames();
      String text = PieceService.nameWithTag(piece) + ": " + what + (condition.getNote() == null ? "" : (what.isEmpty() ? "" : ". ") + "“" + Bangla.typed(condition.getNote()) + "”")
          + ". Seen by " + me.getFullName() + " during the work.";
      LaundryOrder order = piece.getOrder();
      notificationService.notifyAdmins(MessageKind.stain, order, null, "Found on a piece: " + order.getOrderNumber(), text);
      if (me.getRole() == UserRole.owner || !principalService.may(Right.LEAD_SHOP)) {
        notificationService.notifyShop(MessageKind.stain, piece, null, "Found on a piece: " + order.getOrderNumber(), text);
      }
    }
    return ShopOrderResponse.from(piece.getOrder());
  }

  /** @param takenAt by the clock of the phone */
  @Transactional
  public ShopOrderResponse addPhoto(UUID id, byte[] file, Instant takenAt) {
    byte[] jpeg = PhotoFile.cleaned(file);
    Piece piece = lockPiece(id);
    LaundryOrder order = piece.getOrder();
    User me = mayLookAt(piece);
    Instant now = Instant.now();
    var photo = new Photo();
    photo.setOrder(order);
    photo.setPiece(piece);
    photo.setPurpose(isBeforeWork(piece) ? PhotoPurpose.condition : PhotoPurpose.found);
    photo.setTakenBy(me);
    photo.setTakenAt(takenAt == null || takenAt.isAfter(now) || takenAt.isBefore(now.minus(OLDEST_PHOTO)) ? now : takenAt);
    photo.setStoragePath("orders/" + order.getId() + "/" + UUID.randomUUID() + ".jpg");
    boolean isFirst = photo.getPurpose() == PhotoPurpose.condition && !photoRepository.existsByOrderIdAndPurpose(order.getId(), PhotoPurpose.condition);
    photoStore.save(photo.getStoragePath(), jpeg);
    piece.getPhotos().add(photoRepository.save(photo));
    if (isFirst) {
      notificationService.notifyUser(order.getCustomer(), MessageKind.condition, order, order.getId(), "Photos of your clothes: " + order.getOrderNumber(),
          "We have photographed them before the work. You find the photos on the page of the order.");
    }
    return ShopOrderResponse.from(order);
  }

  /** On the wrong piece, or a wrong tap. Only by the same person and only for a short time: later it is proof. */
  @Transactional
  public ShopOrderResponse strikeCondition(UUID pieceId, UUID id) {
    Piece piece = lockPiece(pieceId);
    PieceCondition condition = piece.getConditions().stream().filter(one -> one.getId().equals(id)).findFirst().orElseThrow(ConditionService::isGone);
    mustBeFresh(condition.getRecordedBy(), condition.getSavedAt());
    condition.setStruckAt(Instant.now());
    condition.setStruckBy(condition.getRecordedBy());
    conditionRepository.saveAndFlush(condition);
    piece.getConditions().remove(condition);
    return ShopOrderResponse.from(piece.getOrder());
  }

  @Transactional
  public ShopOrderResponse strikePhoto(UUID pieceId, UUID id) {
    Piece piece = lockPiece(pieceId);
    Photo photo = piece.getPhotos().stream().filter(one -> one.getId().equals(id)).findFirst().orElseThrow(ConditionService::isGone);
    mustBeFresh(photo.getTakenBy(), photo.getSavedAt());
    if (piece.getPhotos().size() == 1 && (!piece.getQuestions().isEmpty() || piece.getMark() == PieceMark.refused)) {
      throw new BadRequestException("The customer reads about this photo already. Please take a better one first.");
    }
    photo.setStruckAt(Instant.now());
    photo.setStruckBy(photo.getTakenBy());
    photoRepository.saveAndFlush(photo);
    piece.getPhotos().remove(photo);
    return ShopOrderResponse.from(piece.getOrder());
  }

  private void mustBeFresh(User who, Instant savedAt) {
    if (!who.getId().equals(principalService.currentUser().getId()) || savedAt.isBefore(Instant.now().minus(ShopOrderResponse.WRONG_MARK))) {
      throw new BadRequestException("This cannot be taken back any more. It stays as proof.");
    }
  }

  private static NotFoundException isGone() {
    return new NotFoundException("This was taken back already.");
  }

  /** The picture itself, for people who may see the order. The people of the shop see everything but the reports of customers. */
  @Transactional(readOnly = true)
  public byte[] photo(UUID id) {
    Photo photo = photoRepository.findById(id).orElseThrow(() -> new NotFoundException("Photo not found"));
    boolean fromTheShop = photo.getPurpose() != PhotoPurpose.claim;
    if (!(principalService.may(Right.SHOP_WORK) && fromTheShop)) {
      orderAccess.load(photo.getOrder().getId());
      if (photo.getPurpose() == PhotoPurpose.found && !principalService.may(Right.SEE_ALL_ORDERS) && !photo.getPiece().isForTheCustomer(photo)) {
        throw new NotFoundException("Photo not found");
      }
    }
    return photoStore.load(photo.getStoragePath());
  }

  /** The office has called the customer about something that was found during the work, or there is nothing to tell. */
  @Transactional
  public OrderResponse tell(UUID id, FindingRequest request) {
    LaundryOrder order = orderRepository.findIdOfPiece(id).flatMap(orderRepository::findForUpdate).orElseThrow(PieceService::pieceNotFound);
    Piece piece = order.getPieces().stream().filter(one -> one.getId().equals(id)).findFirst().orElseThrow();
    if (!piece.hasFindingToTell()) {
      throw new BadRequestException("Nothing new was found on this piece.");
    }
    var decision = new FindingDecision();
    decision.setPiece(piece);
    decision.setCustomerTold(request.told());
    decision.setWords(request.words().trim());
    decision.setDecidedBy(principalService.currentUser());
    piece.getFindingDecisions().add(findingRepository.save(decision));
    if (request.told()) {
      notificationService.notifyUser(order.getCustomer(), MessageKind.condition, order, piece.getId(), "What we told you on the phone: " + order.getOrderNumber(),
          PieceService.nameOf(piece.getItem()) + ": " + Bangla.typed(decision.getWords()));
    }
    return moneyService.shown(order);
  }

  // ── A question to the customer ───────────────────────────────────────────────

  /** The piece lies aside until there is an answer, and the others go on. */
  @Transactional
  public ShopOrderResponse ask(UUID id, String question) {
    Piece piece = lockPiece(id);
    if (!isBeforeWork(piece) || piece.getMark() != null) {
      throw new BadRequestException(piece.getMark() == PieceMark.waiting ? "This piece waits for an answer already." : "The customer can only be asked before the work.");
    }
    mustHaveAPhoto(piece);
    var asked = new PieceQuestion();
    asked.setPiece(piece);
    asked.setQuestion(question.trim());
    asked.setAskedBy(principalService.currentUser());
    asked.setAnswerDueAt(ShopTime.startOf(ShopTime.today().plusDays(2)));
    piece.getQuestions().add(questionRepository.save(asked));
    piece.setMark(PieceMark.waiting);
    LaundryOrder order = piece.getOrder();
    notificationService.notifyUser(order.getCustomer(), MessageKind.question, order, asked.getId(), "A question about " + order.getOrderNumber(),
        PieceService.nameOf(piece.getItem()) + ": " + Bangla.typed(asked.getQuestion()) + " Please say yes or no on the page of the order, or call us. Without an answer until the end of " + ShopTime.text(ShopTime.today().plusDays(1)) + " we clean it gently, and the stain can stay.");
    notificationService.notifyAdmins(MessageKind.stain, order, asked.getId(), "Question to the customer: " + order.getOrderNumber(),
        PieceService.nameWithTag(piece) + ": " + Bangla.typed(asked.getQuestion()));
    return ShopOrderResponse.from(order);
  }

  /** By the customer, or by the office for somebody who calls. */
  @Transactional
  public OrderResponse answer(UUID orderId, UUID questionId, boolean yes) {
    LaundryOrder order = orderAccess.loadForUpdate(orderId);
    PieceQuestion question = order.getPieces().stream().flatMap(piece -> piece.getQuestions().stream()).filter(one -> one.getId().equals(questionId)).findFirst()
        .orElseThrow(() -> new NotFoundException("Question not found"));
    if (question.getAnswer() != null) {
      throw new BadRequestException("This question has an answer already.");
    }
    User me = principalService.currentUser();
    question.answered(yes ? StainAnswer.yes : StainAnswer.no, me);
    goOn(question.getPiece());
    orderSteps.event(order, yes ? "answer_yes" : "answer_no", PieceService.nameOf(question.getPiece().getItem()), me);
    notificationService.notifyShop(MessageKind.stain, question.getPiece(), questionId, (yes ? "Yes: " : "No: ") + order.getOrderNumber(),
        PieceService.nameWithTag(question.getPiece()) + ". " + (yes ? "The customer says yes." : "The customer says no. Please clean it gently and leave the stain."));
    return moneyService.shown(order);
  }

  /** Nobody has answered until the end of the next day. */
  @Scheduled(cron = "0 5 * * * *", zone = "${app.timezone}")
  public void endQuestions() {
    for (UUID id : questionRepository.findOverdue(Instant.now())) {
      try {
        endQuestion(id);
      } catch (RuntimeException ex) {
        // Answered in this moment. If not, the next hour looks again
        log.warn("Question {} stays open: {}", id, ex.getClass().getSimpleName());
      }
    }
  }

  /** Gently, because without a yes nothing is risked. */
  public void endQuestion(UUID id) {
    transaction.executeWithoutResult(work -> end(id));
  }

  private void end(UUID id) {
    LaundryOrder order = questionRepository.findOrder(id).flatMap(orderRepository::findForUpdate).orElseThrow();
    PieceQuestion question = questionRepository.findById(id).orElseThrow();
    if (question.getAnswer() != null) {
      return;
    }
    question.answered(StainAnswer.no_answer, null);
    orderSteps.event(order, "no_answer", PieceService.nameOf(question.getPiece().getItem()), null);
    goOn(question.getPiece());
    notificationService.notifyUser(order.getCustomer(), MessageKind.condition, order, id, "We go on with " + order.getOrderNumber(),
        "We had no answer about " + PieceService.nameOf(question.getPiece().getItem()) + ", so we clean it gently. The stain can stay.");
    notificationService.notifyShop(MessageKind.stain, question.getPiece(), id, "No answer: " + order.getOrderNumber(),
        PieceService.nameWithTag(question.getPiece()) + ". Please clean it gently and leave the stain.");
  }

  private static void goOn(Piece piece) {
    if (piece.getMark() == PieceMark.waiting) {
      piece.goesOnFrom(PartStep.sorted);
    }
  }

  // ── A piece that is not worked on ────────────────────────────────────────────

  /** It goes back untouched and costs nothing. The order gets cheaper by its price, and never dearer. */
  @Transactional
  public ShopOrderResponse refuse(UUID id, String reason) {
    Piece piece = lockPiece(id);
    if (!isBeforeWork(piece) || piece.isTooMuch() || piece.getMark() != null && piece.getMark() != PieceMark.waiting) {
      throw new BadRequestException("A piece can only be refused before the work.");
    }
    mustHaveAPhoto(piece);
    LaundryOrder order = piece.getOrder();
    piece.openQuestion().ifPresent(question -> question.answered(StainAnswer.no_answer, null));
    historyService.orderChanged(order.getId(), "piece", piece.getId(), "mark", piece.getMark(), PieceMark.refused, reason.trim());
    PriceRule.Bill bill = PriceRule.less(order, order.getServicesTotal().subtract(piece.getPrice()));
    piece.setMark(PieceMark.refused);
    piece.setPrice(BigDecimal.ZERO);
    piece.setPriceReason(reason.trim());
    couponService.set(order, bill.discount());
    bill.writeInto(order);
    BigDecimal tooMuch = moneyService.of(order).due().negate();
    notificationService.notifyUser(order.getCustomer(), MessageKind.pieces, order, piece.getId(), "We cannot do one piece: " + order.getOrderNumber(),
        PieceService.nameOf(piece.getItem()) + ": " + Bangla.typed(reason) + ". It comes back untouched and costs nothing. The total is now " + MoneyService.text(bill.total()) + "."
            + (tooMuch.signum() > 0 ? " You get " + MoneyService.text(tooMuch) + " back." : ""));
    if (tooMuch.signum() > 0) {
      notificationService.notifyAccounts(MessageKind.give_back, order, null, "Money to give back: " + order.getOrderNumber(),
          MoneyService.text(tooMuch) + " too much was paid, because one piece goes back untouched.");
    }
    return ShopOrderResponse.from(order);
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private Piece lockPiece(UUID id) {
    LaundryOrder order = orderRepository.findIdOfPiece(id).flatMap(orderRepository::findForUpdate).orElseThrow(PieceService::pieceNotFound);
    Piece piece = order.getPieces().stream().filter(one -> one.getId().equals(id)).findFirst().orElseThrow();
    if (!piece.isInTheShop() || piece.getItem().getPart().getStep() == PartStep.waiting || piece.getAcceptedAt() != null) {
      throw new BadRequestException("This piece is not in work.");
    }
    order.mustNotBeStopped();
    return piece;
  }

  /** The customer answers, or reads a no, and sees in the photo what it is about. */
  private static void mustHaveAPhoto(Piece piece) {
    if (piece.getPhotos().isEmpty()) {
      throw new BadRequestException("Please take a photo of this piece first. The customer sees it together with your words.");
    }
  }

  /** Before the work only the people who know about stains. Afterwards everybody who has it in the hands. */
  private User mayLookAt(Piece piece) {
    User me = principalService.currentUser();
    boolean onlyIrons = principalService.may(Right.IRON) && OTHER_WORK_WITH_PIECES.stream().noneMatch(principalService::may);
    if (onlyIrons && (piece.ironedBy() == null || !piece.ironedBy().getId().equals(me.getId()))) {
      throw PieceService.pieceNotFound();
    }
    if (isBeforeWork(piece) && !principalService.may(Right.CONDITION)) {
      throw new BadRequestException("Before the work the stain expert or the shift lead writes this down.");
    }
    return me;
  }

  private boolean isBeforeWork(Piece piece) {
    return piece.getMark() == PieceMark.waiting || pieceRepository.findWorkBeganAt(piece.getId()) == null;
  }
}
