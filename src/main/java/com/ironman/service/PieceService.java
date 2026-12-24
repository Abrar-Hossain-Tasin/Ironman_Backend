package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.order.ExtraPiecesRequest;
import com.ironman.dto.order.ExtraPiecesResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.shop.CheckRequest;
import com.ironman.dto.shop.OpenBagRequest;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.model.AgreedHow;
import com.ironman.model.CountKind;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartStep;
import com.ironman.model.Piece;
import com.ironman.model.PieceCount;
import com.ironman.model.PieceMark;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.PieceCountRepository;
import com.ironman.repository.PieceRepository;
import com.ironman.repository.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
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
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final PieceRepository pieceRepository;
  private final PieceCountRepository countRepository;
  private final UserRepository userRepository;
  private final BookingService bookingService;
  private final CouponService couponService;
  private final MoneyService moneyService;
  private final StopService stopService;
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
    User me = principalService.currentUser();
    var count = new PieceCount();
    count.setOrder(order);
    count.setKind(CountKind.shop);
    count.setCountedBy(me);
    count.setCountedAt(Instant.now());
    var differences = new ArrayList<String>();
    countedLines(order, request).forEach((item, there) -> {
      count.getLines().add(new PieceCount.Line(item, there));
      List<Piece> fromTheDoor = order.getPieces().stream().filter(piece -> piece.isOf(item)).toList();
      fromTheDoor.stream().skip(there).forEach(piece -> piece.isMissing("with_delivery_man_to_shop", order.visit(StopKind.pickup).getDeliveryMan()));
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
    if (!differences.isEmpty()) {
      notificationService.notifyAdmins(MessageKind.pieces, order, count.getId(), "Other count in the shop: " + order.getOrderNumber(),
          "Door: " + total(order.doorCount()) + ", " + order.doorCount().getCountedBy().getFullName() + ". Shop: " + total(count) + ", "
              + me.getFullName() + ". " + String.join(" ", differences));
      notificationService.notifyUser(order.getCustomer(), MessageKind.pieces, order, count.getId(), "Another count in the shop: " + order.getOrderNumber(),
          "At the door we counted " + total(order.doorCount()) + ", in the shop " + total(count) + " pieces. " + (tooFew ? "We look for what is missing. " : "")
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
    List<Piece> pieces = part.piecesHere();
    if (!pieces.stream().map(Piece::getId).collect(Collectors.toSet()).containsAll(request.arrived())) {
      throw new BadRequestException("Please load the page again. The pieces of this order have changed.");
    }
    if (request.ready() && request.arrived().size() < pieces.size()) {
      throw new BadRequestException("Only " + request.arrived().size() + " of " + pieces.size() + " pieces are here.");
    }
    User me = principalService.currentUser();
    var now = Instant.now();
    pieces.forEach(piece -> {
      boolean here = request.arrived().contains(piece.getId());
      piece.setArrivedAt(!here ? null : piece.getArrivedAt() == null ? now : piece.getArrivedAt());
      if (request.ready()) {
        piece.setAcceptedAt(now);
        piece.setAcceptedBy(me);
      }
    });
    if (request.ready()) {
      orderSteps.part(part, PartStep.ready, me);
      if (order.getStatus() == OrderStatus.ready) {
        notificationService.notifyAdmins(MessageKind.ready, order, null, "Ready: " + order.getOrderNumber(),
            "Return: " + StopService.visitText(order.visit(StopKind.delivery)) + ".");
        stopService.showInOrder(order.visit(StopKind.delivery), null);
      }
    }
    return ShopOrderResponse.from(order);
  }

  // ── Missing and found ────────────────────────────────────────────────────────

  /** The office and the owner know it at once. The other pieces go on. */
  @Transactional
  public ShopOrderResponse missing(UUID pieceId) {
    Piece piece = lockPiece(pieceId);
    if (!piece.isHere() || piece.getMark() == PieceMark.waiting || piece.getAcceptedAt() != null || piece.getItem().getPart().getStep().compareTo(PartStep.sorted) < 0) {
      throw new BadRequestException("Only a piece that is in work can be missed.");
    }
    var place = pieceRepository.findPlace(pieceId);
    User last = place.getPerson() != null ? userRepository.findById(place.getPerson()).orElse(null) : null;
    OrderPart part = piece.getItem().getPart();
    // At the final check it is missed by the packer. The one who had it before is the ironer
    piece.isMissing(place.getPlace(), last != null ? last : part.getIroner());
    LaundryOrder order = part.getOrder();
    notificationService.notifyAdmins(MessageKind.pieces, order, null, "A piece is missing: " + order.getOrderNumber(),
        nameOf(piece.getItem()) + (piece.getLastPerson() == null ? "." : ", last with " + piece.getLastPerson().getFullName() + "."));
    notificationService.notifyUser(order.getCustomer(), MessageKind.pieces, order, null, "We are looking for a piece: " + order.getOrderNumber(),
        nameOf(piece.getItem()) + " is not where it should be. The other pieces go on, and you hear from us.");
    return ShopOrderResponse.from(order);
  }

  /** It goes on with its part. If that was ready already, it is not ready any more. */
  @Transactional
  public ShopOrderResponse found(UUID pieceId) {
    Piece piece = lockPiece(pieceId);
    if (piece.getMark() != PieceMark.missing) {
      throw new BadRequestException("This piece is not missing.");
    }
    LaundryOrder order = piece.getOrder();
    User me = principalService.currentUser();
    piece.isFound();
    OrderPart part = piece.getItem().getPart();
    if (part.getStep() == PartStep.ready) {
      if (order.getStatus() == OrderStatus.delivery_planned) {
        orderSteps.to(order, OrderStatus.ready, me, Instant.now(), null);
      }
      orderSteps.part(part, PartStep.sorted, me);
    }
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
    List<Piece> extras = waiting(order);
    if (extras.isEmpty()) {
      throw new BadRequestException("Nothing waits for an answer any more.");
    }
    User me = principalService.currentUser();
    if (request.doThem()) {
      PriceRule.Bill bill = billWithExtras(order);
      if (bill.total().compareTo(request.total()) != 0) {
        throw new BadRequestException("The total is " + bill.total().stripTrailingZeros().toPlainString() + " taka. Please tell the customer again.");
      }
      extras.forEach(piece -> {
        piece.setMark(null);
        piece.setPrice(piece.getItem().getUnitPrice());
        piece.setPriceReason(null);
      });
      couponService.recount(order, bill.services());
      bill.writeInto(order);
      var count = new PieceCount();
      count.setOrder(order);
      count.setKind(CountKind.office);
      count.setCountedBy(me);
      count.setAgreedName(request.agreedName().trim());
      count.setAgreedHow(AgreedHow.call);
      count.setAgreedTotal(bill.total());
      count.setReason(extras.size() + (extras.size() == 1 ? " piece" : " pieces") + " more in the bag than at the door");
      count.setCountedAt(Instant.now());
      order.getItems().forEach(item -> count.getLines().add(new PieceCount.Line(item, (int) order.getPieces().stream()
          .filter(piece -> piece.isOf(item) && !PieceMark.NEVER_HERE.contains(piece.getMark())).count())));
      order.getCounts().add(countRepository.save(count));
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

  private PriceRule.Bill billWithExtras(LaundryOrder order) {
    BigDecimal services = waiting(order).stream().map(piece -> piece.getItem().getUnitPrice()).reduce(order.getServicesTotal(), BigDecimal::add);
    return PriceRule.bill(services, order.getSettings(), order.getExtraTripCharge(), couponService.discountFor(order, services), order.getCreditAmount());
  }

  private static List<Piece> waiting(LaundryOrder order) {
    return order.getPieces().stream().filter(piece -> piece.isExtra() && piece.getMark() == PieceMark.waiting).toList();
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private LaundryOrder lock(UUID id) {
    return orderRepository.findForUpdate(id).orElseThrow(PieceService::notFound);
  }

  private Piece lockPiece(UUID id) {
    LaundryOrder order = lock(orderRepository.findIdOfPiece(id).orElseThrow(() -> new NotFoundException("Piece not found")));
    if (!OrderStatus.IN_THE_SHOP.contains(order.getStatus()) && order.getStatus() != OrderStatus.delivery_planned) {
      throw new BadRequestException("This order is not in the shop.");
    }
    return order.getPieces().stream().filter(piece -> piece.getId().equals(id)).findFirst().orElseThrow();
  }

  private static int total(PieceCount count) {
    return count.getLines().stream().mapToInt(PieceCount.Line::getQuantity).sum();
  }

  private static String nameOf(OrderItem item) {
    return item.getClothingType().getName() + ", " + item.getServiceCategory().getName();
  }

  private static NotFoundException notFound() {
    return new NotFoundException("Order not found");
  }
}
