package com.ironman.service;

import com.ironman.dto.shop.JustDoneResponse;
import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.dto.shop.BagResponse;
import com.ironman.dto.shop.BoardResponse;
import com.ironman.dto.shop.FoundOrderResponse;
import com.ironman.dto.shop.IronerRequest;
import com.ironman.dto.shop.ShopOrderResponse;
import com.ironman.dto.shop.StepRequest;
import com.ironman.dto.shop.WrongTapResponse;
import com.ironman.model.Handover;
import com.ironman.model.HandoverDirection;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderPart;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartKind;
import com.ironman.model.PartStep;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.HandoverRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderTrackingRepository;
import com.ironman.repository.PieceRepository;
import com.ironman.repository.UserRepository;
import java.time.Duration;
import java.time.Instant;
import java.util.Collection;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The bags that come in, and the way of every order through the shop. */
@Service
@RequiredArgsConstructor
public class ShopFloorService {
  /** So long the washer and the ironer take a wrong tap back themselves. */
  private static final Duration WRONG_TAP = WrongTapResponse.WRONG_TAP;

  private final PrincipalService principalService;
  private final RightsService rightsService;
  private final LaundryOrderRepository orderRepository;
  private final HandoverRepository handoverRepository;
  private final PieceRepository pieceRepository;
  private final UserRepository userRepository;
  private final OrderSteps orderSteps;
  private final OrderTrackingRepository tracking;
  private final NotificationService notificationService;

  // ── Bags in ──────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<BagResponse> bags() {
    return orderRepository.findByStatusOrderByPickedUpAt(OrderStatus.picked_up).stream()
        .sorted(Comparator.comparing((LaundryOrder order) -> !order.sameDayIsOpen())).map(BagResponse::from).toList();
  }

  /** The pieces are counted later, when the bag is opened. */
  @Transactional
  public BagResponse receive(String bagNumber) {
    User me = principalService.currentUser();
    LaundryOrder order = orderRepository.findWithBag(bagNumber.trim(), OrderStatus.picked_up)
        .flatMap(orderRepository::findForUpdate)
        .filter(found -> found.getStatus() == OrderStatus.picked_up)
        .orElseThrow(() -> new NotFoundException("No bag with the number " + bagNumber.trim() + " is on its way to the shop."));
    Stop pickup = order.visit(StopKind.pickup);
    var handover = new Handover();
    handover.setOrder(order);
    handover.setStop(pickup);
    handover.setDirection(HandoverDirection.into_shop);
    handover.setDeliveryMan(pickup.getDeliveryMan());
    handover.setShopPerson(me);
    handover.setBagCount(order.getBagCount());
    handoverRepository.save(handover);
    orderSteps.to(order, OrderStatus.in_shop, me, handover.getHandedAt(), null);
    notificationService.notifyUser(pickup.getDeliveryMan(), MessageKind.bag, order, null, "Bag " + order.getBagNumber() + " received",
        me.getFullName() + " has it now. Order " + order.getOrderNumber() + ".");
    return BagResponse.from(order);
  }

  /** The bags that this person has just taken in, and nobody has opened. Also after the page was opened again. */
  @Transactional(readOnly = true)
  public List<WrongTapResponse> justReceived() {
    return handoverRepository.findTakenIn(principalService.currentUser().getId(), Instant.now().minus(WRONG_TAP)).stream()
        .filter(handover -> handover.getOrder().getStatus() == OrderStatus.in_shop)
        .map(handover -> WrongTapResponse.of(handover.getOrder(), handover.getHandedAt())).toList();
  }

  /** "Received" was a wrong tap: the delivery man still has the bag, and he hears it. */
  @Transactional
  public BagResponse notReceived(UUID orderId) {
    User me = principalService.currentUser();
    LaundryOrder order = orderRepository.findForUpdate(orderId).orElseThrow(() -> new NotFoundException("Order not found"));
    Handover handover = handoverRepository.findTakenIn(me.getId(), Instant.now().minus(WRONG_TAP)).stream()
        .filter(one -> one.getOrder().getId().equals(orderId) && order.getStatus() == OrderStatus.in_shop).findFirst()
        .orElseThrow(() -> new BadRequestException("This cannot be taken back any more. Please tell the office."));
    handover.strike(me, "“Received” was a wrong tap");
    orderSteps.bagIsNotIn(order, me);
    notificationService.notifyUser(handover.getDeliveryMan(), MessageKind.bag, order, null, "Bag " + order.getBagNumber() + " is not in the shop yet",
        me.getFullName() + " tapped by mistake. Please give it to the shop. Order " + order.getOrderNumber() + ".");
    return BagResponse.from(order);
  }

  // ── The board ────────────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public BoardResponse board() {
    return new BoardResponse(firstDueFirst(orderRepository.findByStatusIn(EnumSet.range(OrderStatus.in_shop, OrderStatus.final_check))), ironers());
  }

  /** With the number of pieces that lie with them now. */
  @Transactional(readOnly = true)
  public List<BoardResponse.Ironer> ironers() {
    var inWork = orderRepository.findWithPartAt(PartStep.ironing).stream().flatMap(order -> order.getParts().stream()).filter(part -> part.getStep() == PartStep.ironing)
        .collect(Collectors.groupingBy(part -> part.getIroner().getId(), Collectors.summingInt(OrderPart::piecesToIron)));
    return rightsService.whoDo(Right.IRON).stream()
        .map(ironer -> new BoardResponse.Ironer(ironer.getId(), ironer.getFullName(), inWork.getOrDefault(ironer.getId(), 0))).toList();
  }

  /** For the stain expert: what is still to be looked at, and what is in the cleaning now. */
  @Transactional(readOnly = true)
  public List<ShopOrderResponse> stains() {
    return firstDueFirst(orderRepository.findWithPartAt(PartStep.sorted, PartStep.cleaning));
  }

  /** One tap, and the whole order or its dry cleaning is one step further. */
  @Transactional
  public ShopOrderResponse next(UUID id, StepRequest request) {
    OrderPart part = lockPart(id, request.from());
    if (part.getStep() == PartStep.waiting) {
      throw new BadRequestException("Please open the bag and count first.");
    }
    if (part.getStep() == PartStep.final_check) {
      throw new BadRequestException("The final check says when it is ready.");
    }
    if (part.isHeldUp()) {
      throw new BadRequestException("There is nothing to do yet. It waits for the customer's answer.");
    }
    goOn(part, request.ironerId());
    return ShopOrderResponse.from(part.getOrder());
  }

  /** For a tap that was wrong. */
  @Transactional
  public ShopOrderResponse back(UUID id, StepRequest request) {
    OrderPart part = lockPart(id, request.from());
    PartStep before = part.stepBefore();
    if (part.getStep() == PartStep.ready || before == null || before == PartStep.waiting) {
      throw new BadRequestException("From here nothing goes back.");
    }
    part.piecesTogether().stream().filter(piece -> piece.getAcceptedAt() == null).forEach(piece -> piece.setArrivedAt(null));
    if (before == PartStep.ironing && part.getIroner() == null) {
      throw new BadRequestException("Nobody has ironed it yet.");
    }
    // From the ironing back to the cleaning it is still clean: the washer does not get it a second time
    Instant cleanSince = part.getStep() == PartStep.ironing && before == PartStep.cleaning ? part.getStepSince() : null;
    orderSteps.part(part, before, principalService.currentUser());
    part.setWashedAt(cleanSince);
    return ShopOrderResponse.from(part.getOrder());
  }

  @Transactional
  public ShopOrderResponse giveToIroner(UUID id, IronerRequest request) {
    OrderPart part = lockPart(id, PartStep.ironing);
    if (!part.getIroner().getId().equals(request.ironerId())) {
      User before = part.getIroner();
      part.setIroner(ironer(request.ironerId()));
      tellIroner(part);
      notificationService.notifyUser(before, MessageKind.ironing, part.getOrder(), null, "Not yours any more: " + part.getOrder().getOrderNumber(),
          part.getIroner().getFullName() + " irons it now.");
    }
    return ShopOrderResponse.from(part.getOrder());
  }

  // ── The washer's list ────────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<ShopOrderResponse> washing() {
    return firstDueFirst(orderRepository.findWithPartAt(PartStep.sorted, PartStep.cleaning).stream()
        .filter(order -> order.getParts().stream().anyMatch(OrderPart::isInTheWash)).toList());
  }

  /** Into the machine. A second tap changes nothing. */
  @Transactional
  public ShopOrderResponse wash(UUID id) {
    OrderPart part = lockPart(id, PartKind.laundry);
    return part.getStep() == PartStep.sorted ? next(id, new StepRequest(PartStep.sorted, null)) : ShopOrderResponse.from(part.getOrder());
  }

  /** Clean. The shift lead gives it to an ironer. What needs no ironing goes to the final check at once. */
  @Transactional
  public ShopOrderResponse washed(UUID id) {
    return clean(lockPart(id, PartKind.laundry));
  }

  /** The same for dry cleaning, by the stain expert. The shift lead can do it on the board too. */
  @Transactional
  public ShopOrderResponse dryCleaned(UUID id) {
    OrderPart part = lockPart(id, PartKind.dry_cleaning);
    if (part.getStep() == PartStep.sorted) {
      throw new BadRequestException("The cleaning has not begun yet.");
    }
    if (part.isHeldUp()) {
      throw new BadRequestException("There is nothing to do yet. It waits for the customer's answer.");
    }
    return clean(part);
  }

  private ShopOrderResponse clean(OrderPart part) {
    if (part.getStep() == PartStep.cleaning && part.nextStep() != PartStep.ironing) {
      return next(part.getId(), new StepRequest(PartStep.cleaning, null));
    }
    if (part.getStep() == PartStep.cleaning && part.getWashedAt() == null) {
      part.setWashedAt(Instant.now());
      part.setWashedBy(principalService.currentUser());
    }
    return ShopOrderResponse.from(part.getOrder());
  }

  /** "Washed" or "Start washing" was a wrong tap. Later the shift lead moves it. */
  @Transactional
  public ShopOrderResponse notWashed(UUID id) {
    OrderPart part = lockPart(id, PartKind.laundry);
    if (isWashedLately(part)) {
      part.setWashedAt(null);
      return ShopOrderResponse.from(part.getOrder());
    }
    if (isStartedLately(part)) {
      orderSteps.part(part, PartStep.sorted, principalService.currentUser());
      return ShopOrderResponse.from(part.getOrder());
    }
    return undone(part, PartStep.cleaning);
  }

  /** "Cleaned" was a wrong tap. What the shift lead has moved, the shift lead moves back. */
  @Transactional
  public ShopOrderResponse notDryCleaned(UUID id) {
    OrderPart part = lockPart(id, PartKind.dry_cleaning);
    if (isWashedLately(part)) {
      part.setWashedAt(null);
      return ShopOrderResponse.from(part.getOrder());
    }
    if (part.getStep() == PartStep.final_check && !hasTapped(principalService.currentUser().getId(), part)) {
      throw new BadRequestException("The shift lead has moved this order. Please talk to them.");
    }
    return undone(part, PartStep.cleaning);
  }

  /** As if nothing had happened. The history has both taps. */
  private ShopOrderResponse undone(OrderPart part, PartStep before) {
    if (!canBeUndone(part, before)) {
      throw new BadRequestException("This cannot be taken back any more. Please tell the shift lead.");
    }
    orderSteps.part(part, before, principalService.currentUser());
    return ShopOrderResponse.from(part.getOrder());
  }

  private OrderPart lockPart(UUID id, PartKind kind) {
    OrderPart part = lockPart(id, (PartStep) null);
    if (part.getKind() != kind) {
      throw new NotFoundException("This is not on your list.");
    }
    return part;
  }

  // ── The ironer's own list ────────────────────────────────────────────────────

  @Transactional(readOnly = true)
  public List<ShopOrderResponse> myIroning() {
    UUID me = principalService.currentUser().getId();
    return firstDueFirst(orderRepository.findIronedBy(me)).stream().map(order -> order.onlyIronedBy(me)).toList();
  }

  // ── A wrong tap ──────────────────────────────────────────────────────────────

  /** What this person has washed a moment ago and can still take back, the last one first. Also after the page was opened again. */
  @Transactional(readOnly = true)
  public List<JustDoneResponse> justWashed() {
    UUID me = principalService.currentUser().getId();
    return justDone(part -> part.getKind() == PartKind.laundry
            && (isWashedLately(part) && isWashedBy(me, part) || isStartedLately(part) && hasTapped(me, part, PartStep.cleaning) || canBeUndone(part, PartStep.cleaning) && hasTapped(me, part)),
        part -> part.getWashedAt() == null ? part.getStepSince() : part.getWashedAt());
  }

  /** The same for the dry cleaning. */
  @Transactional(readOnly = true)
  public List<JustDoneResponse> justDryCleaned() {
    UUID me = principalService.currentUser().getId();
    return justDone(part -> part.getKind() == PartKind.dry_cleaning && (isWashedLately(part) && isWashedBy(me, part) || canBeUndone(part, PartStep.cleaning) && hasTapped(me, part)),
        part -> part.getWashedAt() == null ? part.getStepSince() : part.getWashedAt());
  }

  /** The same for the own ironing. */
  @Transactional(readOnly = true)
  public List<JustDoneResponse> justIroned() {
    UUID me = principalService.currentUser().getId();
    return justDone(part -> part.getIroner() != null && part.getIroner().getId().equals(me) && canBeUndone(part, PartStep.ironing) && hasTapped(me, part), OrderPart::getStepSince);
  }

  private List<JustDoneResponse> justDone(Predicate<OrderPart> wanted, Function<OrderPart, Instant> since) {
    return orderRepository.findPartsDoneSince(Instant.now().minus(WRONG_TAP)).stream().filter(part -> !part.getOrder().waitsForTheYes()).filter(wanted)
        .sorted(Comparator.comparing(since).reversed()).map(part -> new JustDoneResponse(part.getId(), part.getOrder().getOrderNumber(), part.getOrder().busyParts().size() > 1 ? part.getKind() : null,
            isStartedLately(part), JustDoneResponse.Clothes.of(part), since.apply(part),
            since.apply(part).plus(WRONG_TAP))).toList();
  }

  /** Nobody is written down for what was washed before 30 December 2026. */
  private static boolean isWashedBy(UUID person, OrderPart part) {
    return part.getWashedBy() == null || part.getWashedBy().getId().equals(person);
  }

  private static boolean isWashedLately(OrderPart part) {
    return part.getStep() == PartStep.cleaning && part.getWashedAt() != null && part.getWashedAt().isAfter(Instant.now().minus(WRONG_TAP));
  }

  /** In the machine for a moment only. Dry cleaning is not on this list. */
  private static boolean isStartedLately(OrderPart part) {
    return part.getKind() == PartKind.laundry && part.getStep() == PartStep.cleaning && part.getWashedAt() == null && part.stepBefore() == PartStep.sorted
        && part.getStepSince().isAfter(Instant.now().minus(WRONG_TAP));
  }

  /** What the shift lead has moved is no wrong tap of the ironer. */
  private boolean hasTapped(UUID person, OrderPart part) {
    return hasTapped(person, part, PartStep.final_check);
  }

  /** Whether this person has brought it to this step the last time. */
  private boolean hasTapped(UUID person, OrderPart part, PartStep step) {
    return tracking.findByOrderIdOrderByTimestampAscSavedAtAsc(part.getOrder().getId()).stream()
        .filter(line -> step.name().equals(line.getStatus()) && (line.getPart() == null || line.getPart() == part.getKind()))
        .reduce((first, last) -> last).map(line -> line.getUpdatedBy() != null && line.getUpdatedBy().getId().equals(person)).orElse(false);
  }

  /** The packer has not looked at it yet. */
  private static boolean canBeUndone(OrderPart part, PartStep before) {
    return part.getStep() == PartStep.final_check && part.stepBefore() == before && !part.getStepSince().isBefore(Instant.now().minus(WRONG_TAP))
        && part.piecesTogether().stream().allMatch(piece -> piece.getArrivedAt() == null);
  }

  /** Once for the whole order. The clothes go to the final check. */
  @Transactional
  public ShopOrderResponse ironed(UUID id) {
    OrderPart part = lockPart(id, (PartStep) null);
    if (part.getIroner() == null || !part.getIroner().getId().equals(principalService.currentUser().getId())) {
      throw new NotFoundException("This is not on your list.");
    }
    if (part.getStep() == PartStep.ironing) {
      goOn(part, null);
    }
    return ShopOrderResponse.from(part.getOrder());
  }

  /** "Done" was a wrong tap. */
  @Transactional
  public ShopOrderResponse notIroned(UUID id) {
    OrderPart part = lockPart(id, (PartStep) null);
    if (part.getIroner() == null || !part.getIroner().getId().equals(principalService.currentUser().getId())) {
      throw new NotFoundException("This is not on your list.");
    }
    if (!hasTapped(principalService.currentUser().getId(), part)) {
      throw new BadRequestException("The shift lead has moved this order. Please talk to them.");
    }
    return undone(part, PartStep.ironing);
  }

  // ── Where is this order? ─────────────────────────────────────────────────────

  /** By the last digits of its number, as they stand big on every card, or by the number on its bag. The newest comes first. */
  @Transactional(readOnly = true)
  public List<FoundOrderResponse> find(String number) {
    String typed = PhoneNumbers.latin(number).trim().toUpperCase(Locale.ROOT);
    // "B12" and "B 12": a bag belongs to one order until it is opened. Later the same bag goes out with another one, so only the newest counts
    if (!typed.startsWith("IRM") && typed.matches("(?=.*[0-9])(?=.*[A-Z])[A-Z0-9 -]{2,20}")) {
      var bag = orderRepository.findNewestWithBag(typed.replace(" ", ""));
      if (bag.isEmpty()) {
        throw new NotFoundException("No bag with the number " + typed + " is in work.");
      }
      return withPlaces(bag.subList(0, 1));
    }
    if (!typed.matches("[0-9]{1,8}|IRM-[0-9]{8}-[0-9]{4,}")) {
      throw new BadRequestException("Please type the last digits of the order number, or the number on the bag.");
    }
    String end = typed.startsWith("IRM") ? typed : "-" + "0".repeat(Math.max(0, 4 - typed.length())) + typed;
    return withPlaces(orderRepository.findTop5ByOrderNumberEndingWithOrderByCreatedAtDesc(end));
  }

  private List<FoundOrderResponse> withPlaces(List<LaundryOrder> orders) {
    var places = pieceRepository.findPlacesOf(orders.stream().map(LaundryOrder::getId).toList()).stream().collect(Collectors.groupingBy(PieceRepository.AtAPlace::getOrder));
    return orders.stream().map(order -> new FoundOrderResponse(ShopOrderResponse.Heading.from(order), places.getOrDefault(order.getId(), List.of()).stream()
        .map(at -> new FoundOrderResponse.At(at.getPlace(), at.getName(), at.getPieces())).toList())).toList();
  }

  // ── Small steps ──────────────────────────────────────────────────────────────

  private void goOn(OrderPart part, UUID ironerId) {
    PartStep next = part.nextStep();
    if (next == PartStep.ironing) {
      if (ironerId == null) {
        throw new BadRequestException("Please choose who irons it.");
      }
      part.setIroner(ironer(ironerId));
    }
    orderSteps.part(part, next, principalService.currentUser());
    if (next == PartStep.ironing) {
      tellIroner(part);
    }
  }

  private void tellIroner(OrderPart part) {
    int pieces = part.piecesToIron();
    notificationService.notifyUser(part.getIroner(), MessageKind.ironing, part.getOrder(), null, "New work: " + part.getOrder().getOrderNumber(),
        pieces + (pieces == 1 ? " piece" : " pieces") + " to iron.");
  }

  User ironer(UUID id) {
    return userRepository.findById(id).filter(user -> rightsService.does(user, Right.IRON))
        .orElseThrow(() -> new BadRequestException("Please choose an ironer whose account is switched on."));
  }

  /** @param from where the screen showed it. Empty: anywhere */
  private OrderPart lockPart(UUID id, PartStep from) {
    LaundryOrder order = orderRepository.findIdOfPart(id).flatMap(orderRepository::findForUpdate)
        .orElseThrow(() -> new NotFoundException("Order not found"));
    OrderPart part = order.getParts().stream().filter(one -> one.getId().equals(id)).findFirst().orElseThrow();
    if (!OrderStatus.IN_THE_SHOP.contains(order.getStatus()) || from != null && part.getStep() != from) {
      throw new BadRequestException("Somebody was faster. The order is already at another step.");
    }
    order.mustNotBeStopped();
    return part;
  }

  static List<ShopOrderResponse> firstDueFirst(Collection<LaundryOrder> orders) {
    return orders.stream().sorted(Comparator.comparing(LaundryOrder::dueAt).thenComparing(LaundryOrder::getOrderNumber))
        .map(ShopOrderResponse::from).toList();
  }
}
