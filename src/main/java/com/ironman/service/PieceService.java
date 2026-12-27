package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.dto.order.ExtraPiecesRequest;
import com.ironman.dto.order.ExtraPiecesResponse;
import com.ironman.dto.order.NeverCameRequest;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.shop.CheckRequest;
import com.ironman.dto.shop.OpenBagRequest;
import com.ironman.dto.shop.PieceDoneRequest;
import com.ironman.dto.shop.PlacesResponse;
import com.ironman.dto.shop.SendBackRequest;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.dto.shop.SinglePieceResponse;
import com.ironman.dto.shop.TaggedPieceResponse;
import com.ironman.model.AgreedHow;
import com.ironman.model.CheckResult;
import com.ironman.model.CountKind;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
import com.ironman.model.Piece;
import com.ironman.model.PieceCheck;
import com.ironman.model.PieceCount;
import com.ironman.model.PieceMark;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PieceCheckRepository;
import com.ironman.repository.PieceCountRepository;
import com.ironman.repository.PieceRepository;
import com.ironman.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The single pieces: the second count, the final check, and what is missing or too much. */
@Service
@RequiredArgsConstructor
public class PieceService {
  /** It was in the count at the door, and not in the bag. */
  private static final String WITH_THE_BAG = "with_delivery_man_to_shop";

  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final PieceRepository pieceRepository;
  private final PieceCountRepository countRepository;
  private final PieceCheckRepository checkRepository;
  private final UserRepository userRepository;
  private final BookingService bookingService;
  private final CouponService couponService;
  private final MoneyService moneyService;
  private final StopService stopService;
  private final ShopFloorService shopFloorService;
  private final ParcelService parcelService;
  private final IssueService issueService;
  private final OrderAccess orderAccess;
  private final OrderSteps orderSteps;
  private final HistoryService historyService;
  private final NotificationService notificationService;

  // ── The bag is opened ────────────────────────────────────────────────────────

  /** Less than at the door is missing, and more waits for the customer's yes. Both counts stay, with both names. */
  @Transactional
  public ShopOrderResponse open(UUID id, OpenBagRequest request) {
    LaundryOrder order = lock(id);
    if (order.getStatus() != OrderStatus.in_shop) {
      throw new BadRequestException("This bag is already open, or it is not in the shop.");
    }
    order.mustNotBeStopped();
    User me = principalService.currentUser();
    var count = new PieceCount();
    count.setOrder(order);
    count.setKind(CountKind.shop);
    count.setCountedBy(me);
    count.setCountedAt(Instant.now());
    var differences = new ArrayList<String>();
    countedLines(order, request).forEach((item, there) -> {
      count.getLines().add(new PieceCount.Line(item, there));
      List<Piece> fromTheDoor = order.getPieces().stream().filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark())).toList();
      fromTheDoor.stream().skip(there).forEach(piece -> piece.isMissing(WITH_THE_BAG, order.visit(StopKind.pickup).getDeliveryMan()));
      for (int extra = fromTheDoor.size(); extra < there; extra++) {
        order.getPieces().add(pieceRepository.save(Piece.foundInTheBag(item)));
      }
      int difference = there - fromTheDoor.size();
      if (difference != 0) {
        differences.add(Math.abs(difference) + " × " + nameOf(item) + (difference < 0 ? " is missing." : " too much. Please ask the customer."));
      }
    });
    boolean tooFew = order.getPieces().stream().anyMatch(piece -> piece.getMark() == PieceMark.missing);
    boolean tooMany = order.getPieces().stream().anyMatch(piece -> piece.getMark() == PieceMark.waiting);
    if (count.getLines().stream().allMatch(line -> line.getQuantity() == 0)) {
      throw new BadRequestException("Nothing was in the bag? Please tell the office.");
    }
    order.getCounts().add(countRepository.save(count));
    orderSteps.opened(order, me);
    order.getPieces().stream().filter(piece -> piece.getMark() == PieceMark.missing).forEach(piece -> orderSteps.event(order, "missing", nameOf(piece.getItem()), me));
    order.getItems().forEach(item -> order.getPieces().stream().filter(piece -> piece.isOf(item) && piece.isHere())
        .forEach(piece -> piece.setTagNumber(pieceRepository.nextTag())));
    if (!differences.isEmpty()) {
      notificationService.notifyAdmins(MessageKind.pieces, order, count.getId(), "Other count in the shop: " + order.getOrderNumber(),
          (order.agreedCount() == order.doorCount() ? "Door: " : "Agreed in a call: ") + total(order.agreedCount()) + ", " + order.agreedCount().getCountedBy().getFullName() + ". Shop: " + total(count) + ", "
              + me.getFullName() + ". " + String.join(" ", differences));
      notificationService.notifyUser(order.getCustomer(), MessageKind.pieces, order, count.getId(), "Another count in the shop: " + order.getOrderNumber(),
          (order.agreedCount() == order.doorCount() ? "At the door we counted " : "In our call we agreed on ") + total(order.agreedCount()) + ", in the shop " + total(count) + ". " + (tooFew ? "We look for what is missing. " : "")
              + (tooMany ? "We ask you about what is too much. " : "") + "You hear from us.");
    }
    return ShopOrderResponse.from(order);
  }

  private Map<OrderItem, Integer> countedLines(LaundryOrder order, OpenBagRequest request) {
    Map<UUID, Integer> given = new HashMap<>();
    request.lines().forEach(line -> given.put(line.itemId(), line.quantity()));
    List<OrderItem> known = List.copyOf(order.getItems());
    if (given.size() != request.lines().size() || !given.keySet().equals(known.stream().map(OrderItem::getId).collect(Collectors.toSet()))) {
      throw new BadRequestException("Please load the page again and count every line.");
    }
    Map<OrderItem, Integer> counted = new LinkedHashMap<>();
    known.forEach(item -> counted.put(item, given.get(item.getId())));
    if (request.more() != null && !request.more().isEmpty()) {
      request.more().forEach(line -> counted.put(bookingService.addLineInTheShop(order, line), line.quantity()));
      orderRepository.flush(); // the new lines get their ids
    }
    return counted;
  }

  // ── The final check ──────────────────────────────────────────────────────────

  /** Every order with a part that waits for the packer. */
  @Transactional(readOnly = true)
  public List<ShopOrderResponse> checks() {
    return ShopFloorService.firstDueFirst(orderRepository.findWithPartAt(PartStep.final_check));
  }

  /** What has arrived is saved, so everybody sees what still has to come. Only a part with all its pieces is ready. */
  @Transactional
  public ShopOrderResponse check(UUID partId, CheckRequest request) {
    LaundryOrder order = lock(orderRepository.findIdOfPart(partId).orElseThrow(PieceService::notFound));
    OrderPart part = order.getParts().stream().filter(one -> one.getId().equals(partId)).findFirst().orElseThrow();
    if (part.getStep() != PartStep.final_check) {
      throw new BadRequestException("This is not at the final check any more.");
    }
    order.mustNotBeStopped();
    List<Piece> pieces = part.piecesHere().stream().filter(piece -> !piece.isLate()).toList();
    List<Piece> together = part.piecesTogether();
    if (!together.stream().map(Piece::getId).collect(Collectors.toSet()).containsAll(request.arrived())) {
      throw new BadRequestException("Please load the page again. The pieces of this order have changed.");
    }
    if (request.ready() && request.arrived().size() < pieces.size()) {
      throw new BadRequestException("Only " + request.arrived().size() + " of " + pieces.size() + " pieces are here."
          + (together.size() < pieces.size() ? " " + (pieces.size() - together.size()) + " went another way and is not back yet." : ""));
    }
    User me = principalService.currentUser();
    var now = Instant.now();
    together.forEach(piece -> {
      boolean here = request.arrived().contains(piece.getId());
      piece.setArrivedAt(!here ? null : piece.getArrivedAt() == null ? now : piece.getArrivedAt());
      if (request.ready()) {
        accept(piece, me, now);
      }
    });
    if (request.ready()) {
      isReady(part, me);
    }
    return ShopOrderResponse.from(order);
  }

  /** Also when it is packed already, for example because something is wrong with one piece. */
  @Transactional(readOnly = true)
  public ShopOrderResponse inTheShop(UUID orderId) {
    return orderRepository.findById(orderId).filter(order -> order.getPieces().stream().anyMatch(Piece::isInTheShop)).map(ShopOrderResponse::from)
        .orElseThrow(() -> new NotFoundException("This order is not in the shop."));
  }

  /** A single piece that follows after the parcel. */
  @Transactional
  public ShopOrderResponse acceptLate(UUID pieceId) {
    Piece piece = lockPieceInWork(pieceId);
    if (!piece.isLate() || piece.isAside() || piece.getItem().getPart().getStep() != PartStep.ready) {
      throw new BadRequestException("This piece is not at the final check.");
    }
    var now = Instant.now();
    User me = principalService.currentUser();
    piece.setArrivedAt(now);
    accept(piece, me, now);
    parcelService.offerRest(piece.getOrder(), me);
    return ShopOrderResponse.from(piece.getOrder());
  }

  /** A piece that was good already, before another one of the same order came back, is not counted twice. */
  private void accept(Piece piece, User me, Instant when) {
    if (piece.getAcceptedAt() == null) {
      piece.getChecks().add(checkRepository.save(new PieceCheck(piece, CheckResult.accepted, me, when)));
      piece.setAcceptedAt(when);
      piece.setAcceptedBy(me);
    }
  }

  private void isReady(OrderPart part, User me) {
    LaundryOrder order = part.getOrder();
    orderSteps.part(part, PartStep.ready, me);
    if (order.getStatus() == OrderStatus.ready) {
      notificationService.notifyAdmins(MessageKind.ready, order, null, "Ready: " + order.getOrderNumber(),
          "Return: " + StopService.visitText(order.visit(StopKind.delivery)) + ".");
      stopService.showInOrder(order.visit(StopKind.delivery), null);
    }
  }

  /** Not good yet. The piece goes back alone, with the reason, and the parcel waits for it. */
  @Transactional
  public ShopOrderResponse sendBack(UUID pieceId, SendBackRequest request) {
    Piece piece = lockPieceInWork(pieceId);
    OrderPart part = piece.getItem().getPart();
    if (part.getStep().compareTo(PartStep.final_check) < 0 || piece.isAside() || piece.getMark() == PieceMark.refused) {
      throw new BadRequestException("Only a piece that lies at the final check, or in a parcel, can go back.");
    }
    if (request.to() != PartStep.cleaning && request.to() != PartStep.ironing) {
      throw new BadRequestException("Please choose: cleaning or ironing.");
    }
    User ironer = piece.ironedBy();
    if (ironer != null && request.ironerAtFault() == null) {
      throw new BadRequestException("Please say if it was the ironer's fault. The pay depends on it.");
    }
    User me = principalService.currentUser();
    var now = Instant.now();
    LaundryOrder order = piece.getOrder();
    String reason = request.reason().trim();
    boolean wasPacked = piece.getAcceptedAt() != null;
    if (wasPacked && Boolean.TRUE.equals(request.ironerAtFault())) {
      checkRepository.findByPieceIdAndRoundAndResultAndStruckAtIsNull(pieceId, piece.getRound(), CheckResult.accepted).ifPresent(check -> check.strike(me, reason));
      checkRepository.flush();
    }
    var check = new PieceCheck(piece, CheckResult.sent_back, me, now);
    check.setSendTo(request.to());
    check.setReason(reason);
    boolean isPaidAlready = wasPacked && !Boolean.TRUE.equals(request.ironerAtFault());
    check.setIroner(isPaidAlready ? null : ironer);
    check.setIronerAtFault(check.getIroner() == null ? null : request.ironerAtFault());
    piece.getChecks().add(checkRepository.save(check));
    piece.setArrivedAt(null);
    if (wasPacked) {
      piece.setAcceptedAt(null);
      piece.setAcceptedBy(null);
      piece.setRound(piece.getRound() + 1);
      piece.setTagNumber(pieceRepository.nextTag());
    }
    if (request.ironerId() != null) {
      piece.setIroner(shopFloorService.ironer(request.ironerId()));
    }
    piece.setMark(request.to() == PartStep.cleaning ? PieceMark.again_cleaning : PieceMark.again_ironing);
    if (part.getStep() == PartStep.ready && !piece.isLate()) {
      notReadyAnyMore(part, me);
    }
    if (piece.getMark() == PieceMark.again_ironing) {
      tellIroner(piece, reason);
    }
    if (!principalService.may(Right.LEAD_SHOP)) {
      notificationService.notifyShiftLeads(MessageKind.stain, order, null, "Sent back by the final check: " + order.getOrderNumber(), nameWithTag(piece) + ": " + reason + ".");
    }
    return ShopOrderResponse.from(order);
  }

  /** The other pieces stay packed. */
  private void notReadyAnyMore(OrderPart part, User me) {
    LaundryOrder order = part.getOrder();
    if (order.getStatus() == OrderStatus.delivery_planned) {
      orderSteps.to(order, OrderStatus.ready, me, Instant.now(), null);
    }
    orderSteps.part(part, PartStep.final_check, me);
  }

  // ── Single pieces that go their own way ──────────────────────────────────────

  /** What waits for an answer, comes back from the packer, or follows after the parcel. An ironer sees only the own ones. */
  @Transactional(readOnly = true)
  public List<SinglePieceResponse> singlePieces() {
    User me = principalService.currentUser();
    return orderRepository.findWithSinglePieces(PieceMark.ASIDE).stream().sorted(Comparator.comparing(LaundryOrder::dueAt).thenComparing(LaundryOrder::getOrderNumber))
        .flatMap(order -> order.getPieces().stream().filter(piece -> piece.isInTheShop() && (piece.isAside() || piece.isLate() || piece.isRefusedAlone()))
            .filter(piece -> principalService.may(Right.PACK) || isFor(me, piece))
            .map(piece -> SinglePieceResponse.from(order, piece))).toList();
  }

  /** What nobody finds. It can turn up weeks later, long after the others have left. */
  @Transactional(readOnly = true)
  public List<SinglePieceResponse> missingPieces() {
    Instant since = Instant.now().minus(Duration.ofDays(90));
    return orderRepository.findWithMissingPieces(since).stream().flatMap(order -> order.getPieces().stream()
            .filter(piece -> (piece.getMark() == PieceMark.missing || piece.getMark() == PieceMark.lost) && piece.getMissingSince().isAfter(since)))
        .sorted(Comparator.comparing(Piece::getMissingSince).reversed()).map(piece -> SinglePieceResponse.from(piece.getOrder(), piece)).toList();
  }

  /** One step further, alone: from the cleaning to the ironing, and then to the packer. */
  @Transactional
  public ShopOrderResponse done(UUID pieceId, PieceDoneRequest request) {
    Piece piece = lockPieceInWork(pieceId);
    User me = principalService.currentUser();
    if (!isFor(me, piece)) {
      throw new NotFoundException("This is not on your list.");
    }
    if (piece.getMark() != request.from() || piece.getMark() == PieceMark.waiting) {
      throw new BadRequestException("Somebody was faster. This piece is already at another step.");
    }
    piece.goesOnFrom(piece.getMark() == PieceMark.again_cleaning ? PartStep.ironing : PartStep.final_check);
    if (piece.getMark() == PieceMark.again_ironing) {
      if (request.ironerId() != null) {
        piece.setIroner(shopFloorService.ironer(request.ironerId()));
      }
      if (piece.ironedBy() == null) {
        throw new BadRequestException("Please choose who irons it.");
      }
      tellIroner(piece, "It was cleaned again");
    }
    return ShopOrderResponse.from(piece.getOrder());
  }

  /** Ironers have to do only with their own pieces, and washers with what is washed again. */
  private boolean isFor(User me, Piece piece) {
    boolean toIron = piece.getMark() == PieceMark.again_ironing && piece.ironedBy() != null && piece.ironedBy().getId().equals(me.getId());
    boolean toWash = piece.getMark() == PieceMark.again_cleaning && piece.getItem().getPart().getKind() == PartKind.laundry;
    return hasToDoWithAll() || principalService.may(Right.IRON) && toIron || principalService.may(Right.WASH) && toWash;
  }

  private boolean hasToDoWithAll() {
    return principalService.may(Right.LEAD_SHOP) || principalService.may(Right.CONDITION) || !principalService.may(Right.IRON) && !principalService.may(Right.WASH);
  }

  private void tellIroner(Piece piece, String why) {
    if (piece.ironedBy() != null) {
      notificationService.notifyUser(piece.ironedBy(), MessageKind.ironing, piece.getOrder(), null, "One piece again: " + piece.getOrder().getOrderNumber(),
          nameWithTag(piece) + ": " + why + ".");
    }
  }

  /** The customer takes the finished pieces first, and the others follow without a charge. */
  @Transactional
  public OrderResponse restLater(UUID id) {
    LaundryOrder order = orderAccess.loadForUpdate(id);
    order.mustNotBeStopped();
    User me = principalService.currentUser();
    if (!order.canComeInTwo(principalService.may(Right.SEE_ALL_ORDERS))) {
      throw new BadRequestException("This is not possible now. Either nothing is finished yet, or nothing holds the order up.");
    }
    List<Piece> rest = order.piecesThatHoldUp();
    var now = Instant.now();
    rest.forEach(piece -> {
      piece.setLaterAgreedAt(now);
      if (piece.getMark() == null) {
        PartStep step = piece.getItem().getPart().getStep();
        piece.getItem().getPart().setStep(PartStep.ready); // so that the piece falls behind and gets its own mark
        piece.goesOnFrom(step);
        piece.getItem().getPart().setStep(step);
      }
    });
    order.getParts().stream().filter(part -> part.getStep() != PartStep.ready && !part.piecesHere().isEmpty() && part.piecesTogether().isEmpty()).toList()
        .forEach(part -> isReady(part, me));
    historyService.orderChanged(id, "order", id, "rest_later", null, rest.size(), "The finished pieces come first");
    String text = rest.size() + (rest.size() == 1 ? " piece comes" : " pieces come") + " later. This extra trip is free.";
    notificationService.notifyAdmins(MessageKind.pieces, order, null, "In two parts: " + order.getOrderNumber(), text);
    notificationService.notifyUser(order.getCustomer(), MessageKind.own_change, order, null, "The finished pieces come first: " + order.getOrderNumber(), text);
    return moneyService.shown(order);
  }

  // ── Tags ─────────────────────────────────────────────────────────────────────

  /** The tag that was meant is lost or broken. */
  @Transactional
  public ShopOrderResponse changeTag(UUID pieceId, int number) {
    Piece piece = lockPiece(pieceId);
    if (piece.getTagNumber() == null || piece.getAcceptedAt() != null) {
      throw new BadRequestException("This piece has no tag now.");
    }
    if (pieceRepository.findIdByTag(number).filter(other -> !other.equals(pieceId)).isPresent()) {
      throw new BadRequestException("Tag " + number + " is on another piece.");
    }
    historyService.orderChanged(piece.getOrder().getId(), "piece", pieceId, "tag_number", piece.getTagNumber(), number, "Another tag");
    piece.setTagNumber(number);
    return ShopOrderResponse.from(piece.getOrder());
  }

  /** A loose piece lies on the table: which order is it, and where should it be? */
  @Transactional(readOnly = true)
  public TaggedPieceResponse findByTag(int number) {
    UUID id = pieceRepository.findIdByTag(number).orElseThrow(() -> new NotFoundException(pieceRepository.findLastWithTag(number).flatMap(pieceRepository::findById)
        .map(last -> "No piece in work has the tag " + number + ". The last one was: " + nameOf(last.getItem()) + ", " + last.getOrder().getOrderNumber() + ". It is packed.")
        .orElse("No piece in work has the tag " + number + ".")));
    var place = pieceRepository.findPlace(id);
    return new TaggedPieceResponse(ShopOrderResponse.from(pieceRepository.findById(id).orElseThrow().getOrder()), id, place.getPlace(),
        place.getPerson() == null ? null : userRepository.findById(place.getPerson()).map(User::getFullName).orElse(null));
  }

  // ── Where everything is ──────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public PlacesResponse places() {
    var places = new ArrayList<PlacesResponse.Place>();
    pieceRepository.findAllPlaces().stream().collect(Collectors.groupingBy(row -> row.getPlace() + row.getPerson(), LinkedHashMap::new, Collectors.toList())).values()
        .forEach(rows -> places.add(new PlacesResponse.Place(rows.get(0).getPlace(), rows.get(0).getPerson(), rows.get(0).getName(),
            rows.stream().mapToLong(PieceRepository.AtAPlace::getPieces).sum(),
            rows.stream().map(row -> new PlacesResponse.Order(row.getOrder(), row.getNumber(), row.getPieces(), row.getWhat())).toList())));
    return new PlacesResponse(places.stream().mapToLong(PlacesResponse.Place::pieces).sum(), places);
  }

  // ── Missing and found ────────────────────────────────────────────────────────

  /** The office and the owner know it at once. The other pieces go on. */
  @Transactional
  public ShopOrderResponse missing(UUID pieceId) {
    Piece piece = lockPiece(pieceId);
    if (!piece.isHere() || piece.isTooMuch() || piece.getAcceptedAt() != null || piece.getItem().getPart().getStep().compareTo(PartStep.sorted) < 0) {
      throw new BadRequestException("Only a piece that is in work can be missed.");
    }
    var place = pieceRepository.findPlace(pieceId);
    User last = place.getPerson() != null ? userRepository.findById(place.getPerson()).orElse(null) : null;
    OrderPart part = piece.getItem().getPart();
    // At the final check it is missed by the packer. The one who had it before is the ironer
    piece.isMissing(place.getPlace(), last != null ? last : piece.ironedBy());
    LaundryOrder order = part.getOrder();
    orderSteps.event(order, "missing", nameOf(piece.getItem()), principalService.currentUser());
    notificationService.notifyAdmins(MessageKind.pieces, order, null, "A piece is missing: " + order.getOrderNumber(),
        nameOf(piece.getItem()) + (piece.getLastPerson() == null ? "." : ", last with " + piece.getLastPerson().getFullName() + "."));
    notificationService.notifyUser(order.getCustomer(), MessageKind.pieces, order, null, "We are looking for a piece: " + order.getOrderNumber(),
        nameOf(piece.getItem()) + " is not where it should be. The other pieces go on, and you hear from us.");
    parcelService.offerRest(order, principalService.currentUser());
    return ShopOrderResponse.from(order);
  }

  /** It goes on with the others. If they were ready already, they wait for it. If they have left already, it follows them. */
  @Transactional
  public ShopOrderResponse found(UUID pieceId) {
    Piece piece = lockPiece(pieceId);
    if (piece.getMark() != PieceMark.missing && piece.getMark() != PieceMark.lost) {
      throw new BadRequestException("This piece is not missing.");
    }
    LaundryOrder order = piece.getOrder();
    User me = principalService.currentUser();
    if (piece.getMark() == PieceMark.lost) {
      issueService.isFoundAgain(piece);
      piece.setPriceReason("It was lost and is found again, so it comes back free of charge");
    }
    piece.isFound();
    if (piece.getTagNumber() == null) {
      piece.setTagNumber(pieceRepository.nextTag()); // it was not in the bag when it was opened
    }
    OrderPart part = piece.getItem().getPart();
    if (order.getStatus() == OrderStatus.out_for_delivery || order.getStatus() == OrderStatus.delivered) {
      piece.setLaterAgreedAt(Instant.now());
    } else if (part.getStep() == PartStep.ready) {
      notReadyAnyMore(part, me);
    }
    orderSteps.event(order, "found", nameOf(piece.getItem()), me);
    notificationService.notifyAdmins(MessageKind.pieces, order, null, "Found: " + order.getOrderNumber(), nameOf(piece.getItem()) + ", by " + me.getFullName() + ".");
    notificationService.notifyUser(order.getCustomer(), MessageKind.pieces, order, null, "Found: " + order.getOrderNumber(), nameOf(piece.getItem()) + " is here and goes on.");
    return ShopOrderResponse.from(order);
  }

  // ── Too much in the bag: the office asks the customer ────────────────────────

  @Transactional(readOnly = true)
  public ExtraPiecesResponse extras(UUID id) {
    LaundryOrder order = orderRepository.findById(id).orElseThrow(PieceService::notFound);
    List<Piece> extras = waiting(order);
    var lines = order.getItems().stream().map(item -> new ExtraPiecesResponse.Line(item.getClothingType().getName(), item.getServiceCategory().getName(),
        (int) extras.stream().filter(piece -> piece.isOf(item)).count(), item.getUnitPrice())).filter(line -> line.quantity() > 0).toList();
    return new ExtraPiecesResponse(lines, billWithExtras(order).total());
  }

  /** Yes puts them on the bill. No brings them back as they are, and they cost nothing. */
  @Transactional
  public OrderResponse answerExtras(UUID id, ExtraPiecesRequest request) {
    LaundryOrder order = lock(id);
    order.mustNotBeStopped();
    List<Piece> extras = waiting(order);
    if (extras.isEmpty()) {
      throw new BadRequestException("Nothing waits for an answer any more.");
    }
    if (request.doThem()) {
      PriceRule.Bill bill = billWithExtras(order);
      if (bill.total().compareTo(request.total()) != 0) {
        throw new BadRequestException("The total is " + MoneyService.text(bill.total()) + ". Please tell the customer again.");
      }
      extras.forEach(piece -> {
        piece.goesOnFrom(PartStep.sorted);
        piece.setPrice(piece.getItem().getUnitPrice());
        piece.setPriceReason(null);
      });
      couponService.recount(order, bill.services());
      bill.writeInto(order);
      PieceCount count = officeCount(order, request.agreedName().trim(), bill.total(),
          extras.size() + (extras.size() == 1 ? " piece" : " pieces") + " more in the bag than at the door");
      notificationService.notifyUser(order.getCustomer(), MessageKind.count, order, count.getId(), "New count for " + order.getOrderNumber(),
          total(count) + " pieces, " + MoneyService.text(bill.total()) + ". Agreed by " + count.getAgreedName() + " in a call.");
    } else {
      extras.forEach(piece -> {
        piece.setMark(PieceMark.refused);
        piece.setPriceReason("The customer does not want it done");
        historyService.orderChanged(order.getId(), "piece", piece.getId(), "mark", PieceMark.waiting, PieceMark.refused,
            request.agreedName().trim() + " said no in a call");
      });
    }
    return moneyService.shown(order);
  }

  // ── The count at the door was wrong ──────────────────────────────────────────

  /** What the shop did not find in the bag, and the bill without it. */
  @Transactional(readOnly = true)
  public ExtraPiecesResponse notInTheBag(UUID id) {
    LaundryOrder order = orderRepository.findById(id).orElseThrow(PieceService::notFound);
    boolean canChange = order.getStoppedAt() == null && OrderStatus.IN_THE_SHOP.contains(order.getStatus());
    List<Piece> gone = canChange ? notInTheBag(order) : List.of();
    var lines = order.getItems().stream().map(item -> new ExtraPiecesResponse.Line(item.getClothingType().getName(), item.getServiceCategory().getName(),
        (int) gone.stream().filter(piece -> piece.isOf(item)).count(), item.getUnitPrice())).filter(line -> line.quantity() > 0).toList();
    return new ExtraPiecesResponse(lines, billWithout(order, gone).total());
  }

  /** Nobody looks for these pieces any more, and nobody pays for them. Only with the customer's yes: it is their piece. */
  @Transactional
  public OrderResponse neverCame(UUID id, NeverCameRequest request) {
    LaundryOrder order = lock(id);
    order.mustNotBeStopped();
    List<Piece> gone = notInTheBag(order);
    if (gone.isEmpty() || !OrderStatus.IN_THE_SHOP.contains(order.getStatus())) {
      throw new BadRequestException("The count cannot be changed any more.");
    }
    PriceRule.Bill bill = billWithout(order, gone);
    if (bill.total().compareTo(request.total()) != 0) {
      throw new BadRequestException("The total is " + MoneyService.text(bill.total()) + ". Please tell the customer again.");
    }
    String who = request.agreedName().trim();
    gone.forEach(piece -> {
      historyService.orderChanged(order.getId(), "piece", piece.getId(), "mark", PieceMark.missing, PieceMark.not_handed_over, who + " agreed in a call");
      piece.neverCame();
    });
    couponService.recount(order, bill.services());
    bill.writeInto(order);
    PieceCount count = officeCount(order, who, bill.total(), gone.size() + (gone.size() == 1 ? " piece" : " pieces") + " fewer than at the door");
    notificationService.notifyUser(order.getCustomer(), MessageKind.count, order, count.getId(), "New count for " + order.getOrderNumber(),
        total(count) + " pieces, " + MoneyService.text(bill.total()) + ". Agreed by " + count.getAgreedName() + " in a call.");
    return moneyService.shown(order);
  }

  private static List<Piece> notInTheBag(LaundryOrder order) {
    return order.getPieces().stream().filter(piece -> piece.getMark() == PieceMark.missing && WITH_THE_BAG.equals(piece.getLastPlace())).toList();
  }

  private PriceRule.Bill billWithout(LaundryOrder order, List<Piece> gone) {
    BigDecimal services = gone.stream().map(Piece::getPrice).reduce(order.getServicesTotal(), BigDecimal::subtract);
    return PriceRule.bill(order, services, couponService.discountFor(order, services));
  }

  /** What the customer and the office have agreed on in a call counts from now on. */
  PieceCount officeCount(LaundryOrder order, String agreedName, BigDecimal total, String reason) {
    var count = new PieceCount();
    count.setOrder(order);
    count.setKind(CountKind.office);
    count.setCountedBy(principalService.currentUser());
    count.setAgreedName(agreedName);
    count.setAgreedHow(AgreedHow.call);
    count.setAgreedTotal(total);
    count.setReason(reason);
    count.setCountedAt(Instant.now());
    order.getItems().forEach(item -> count.getLines().add(new PieceCount.Line(item, (int) order.getPieces().stream()
        .filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark())).count())));
    order.getCounts().add(countRepository.save(count));
    return count;
  }

  private PriceRule.Bill billWithExtras(LaundryOrder order) {
    BigDecimal services = waiting(order).stream().map(piece -> piece.getItem().getUnitPrice()).reduce(order.getServicesTotal(), BigDecimal::add);
    return PriceRule.bill(order, services, couponService.discountFor(order, services));
  }

  private static List<Piece> waiting(LaundryOrder order) {
    return order.getPieces().stream().filter(Piece::isTooMuch).toList();
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private LaundryOrder lock(UUID id) {
    return orderRepository.findForUpdate(id).orElseThrow(PieceService::notFound);
  }

  private Piece lockPieceInWork(UUID id) {
    Piece piece = lockPiece(id);
    piece.getOrder().mustNotBeStopped();
    return piece;
  }

  private Piece lockPiece(UUID id) {
    LaundryOrder order = lock(orderRepository.findIdOfPiece(id).orElseThrow(PieceService::pieceNotFound));
    Piece found = order.getPieces().stream().filter(piece -> piece.getId().equals(id)).findFirst().orElseThrow();
    if (order.getStatus().compareTo(OrderStatus.in_shop) < 0 || order.getStatus().compareTo(OrderStatus.delivered) > 0 || found.getDeliveryStop() != null) {
      throw new BadRequestException("This piece is not in the shop.");
    }
    return found;
  }

  static int total(PieceCount count) {
    return count.getLines().stream().mapToInt(PieceCount.Line::getQuantity).sum();
  }

  static String nameWithTag(Piece piece) {
    return nameOf(piece.getItem()) + (piece.getTagNumber() == null ? "" : ", tag " + piece.getTagNumber());
  }

  static NotFoundException pieceNotFound() {
    return new NotFoundException("Piece not found");
  }

  static String nameOf(OrderItem item) {
    return item.getClothingType().getName() + ", " + item.getServiceCategory().getName();
  }

  private static NotFoundException notFound() {
    return new NotFoundException("Order not found");
  }
}
