package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.payment.Money;
import com.ironman.dto.shop.HandOutRequest;
import com.ironman.dto.shop.ParcelResponse;
import com.ironman.dto.shop.TakeBackRequest;
import com.ironman.model.Handover;
import com.ironman.model.HandoverDirection;
import com.ironman.model.LaundryOrder;
import com.ironman.model.MessageKind;
import com.ironman.model.OrderStatus;
import com.ironman.model.Piece;
import com.ironman.model.PieceMark;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.repository.HandoverRepository;
import com.ironman.repository.LaundryOrderRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Packed parcels between the shop and the delivery men. Each time both names are saved. */
@Service
@RequiredArgsConstructor
public class ParcelService {
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final HandoverRepository handoverRepository;
  private final MoneyService moneyService;
  private final StopService stopService;
  private final OrderSteps orderSteps;
  private final NotificationService notificationService;

  /** What is packed, and what is out. The next one to leave stands first. */
  @Transactional(readOnly = true)
  public List<ParcelResponse> parcels() {
    List<LaundryOrder> orders = orderRepository.findByStatusIn(EnumSet.of(OrderStatus.ready, OrderStatus.delivery_planned, OrderStatus.out_for_delivery));
    Map<UUID, Money> money = moneyService.of(orders);
    Map<UUID, Integer> bags = orders.isEmpty() ? Map.of() : handoverRepository.findOut(orders.stream().map(LaundryOrder::getId).toList()).stream()
        .collect(Collectors.toMap(handover -> handover.getOrder().getId(), Handover::getBagCount, (first, last) -> last));
    return orders.stream().sorted(Comparator.comparing(LaundryOrder::dueAt).thenComparing(LaundryOrder::getOrderNumber))
        .map(order -> shown(order, money.get(order.getId()), bags.get(order.getId()))).toList();
  }

  /** The delivery man stands next to the packer, and both have read the number and the amount. */
  @Transactional
  public ParcelResponse handOut(UUID id, HandOutRequest request) {
    LaundryOrder order = lock(id);
    if (order.getStatus() != OrderStatus.ready && order.getStatus() != OrderStatus.delivery_planned) {
      throw new BadRequestException(order.getStatus() == OrderStatus.out_for_delivery ? "This parcel has left already." : "This order is not ready.");
    }
    Stop visit = order.visit(StopKind.delivery);
    if (visit.getState() != StopState.planned) {
      throw new BadRequestException(StopState.MISSED.contains(visit.getState()) || order.restNeedsTime() ? "The customer has not chosen a new time yet."
          : "No delivery man has this parcel yet. The office gives it to somebody.");
    }
    BigDecimal due = moneyService.of(order).dueNow().max(BigDecimal.ZERO);
    if (due.compareTo(request.due()) != 0) {
      throw new BadRequestException("The amount is " + MoneyService.text(due) + " now. Please read it to the delivery man again.");
    }
    User me = principalService.currentUser();
    order.getPieces().stream().filter(piece -> piece.getAcceptedAt() != null && piece.isInTheShop()).forEach(piece -> piece.setDeliveryStop(visit));
    var handover = handover(order, visit, HandoverDirection.out_of_shop, me, request.bagCount());
    handover.setAmountDue(due);
    handoverRepository.save(handover);
    orderSteps.to(order, OrderStatus.out_for_delivery, me, handover.getHandedAt(), "With " + visit.getDeliveryMan().getFullName());
    return shown(order, moneyService.of(order), request.bagCount());
  }

  /** Nobody took it, or there was no time. It is in the shop again, and goes out with the next visit. */
  @Transactional
  public ParcelResponse takeBack(UUID id, TakeBackRequest request) {
    LaundryOrder order = lock(id);
    if (order.getStatus() != OrderStatus.out_for_delivery) {
      throw new BadRequestException("This parcel is not with a delivery man.");
    }
    Stop visit = order.parcelVisit().orElseThrow();
    User me = principalService.currentUser();
    List<Handover> out = handoverRepository.findOut(List.of(id));
    int wentOut = out.get(out.size() - 1).getBagCount();
    if (request.bagCount() > wentOut) {
      throw new BadRequestException((wentOut == 1 ? "Only 1 bag" : "Only " + wentOut + " bags") + " went out with this parcel. Please count again.");
    }
    if (request.bagCount() < wentOut && !Boolean.TRUE.equals(request.fewer())) {
      throw new BadRequestException(wentOut + " bags went out with this parcel. Please ask " + visit.getDeliveryMan().getFullName() + " where the rest is.");
    }
    order.piecesOf(visit).forEach(piece -> piece.setDeliveryStop(null));
    if (StopState.NOT_FINISHED.contains(visit.getState())) {
      visit.setState(StopState.planned);
      visit.setOnTheWayAt(null);
      visit.setArrivedAt(null);
    }
    handoverRepository.save(handover(order, visit, HandoverDirection.back_to_shop, me, request.bagCount()));
    orderSteps.to(order, OrderStatus.ready, me, Instant.now(), "Back from " + visit.getDeliveryMan().getFullName());
    stopService.showInOrder(order.visit(StopKind.delivery), me);
    notificationService.notifyUser(visit.getDeliveryMan(), MessageKind.bag, order, null, "Parcel " + order.getOrderNumber() + " is back in the shop",
        me.getFullName() + " has it now.");
    if (request.bagCount() < wentOut) {
      notificationService.notifyAdmins(MessageKind.bag, order, null, "A bag is missing: " + order.getOrderNumber(),
          wentOut + " bags went out with " + visit.getDeliveryMan().getFullName() + ", and " + request.bagCount() + " came back. " + me.getFullName() + " has counted.");
    }
    return shown(order, moneyService.of(order), null);
  }

  /** The first parcel has arrived, and the pieces that followed are packed. The customer chooses when they come. */
  void offerRest(LaundryOrder order, User who) {
    if (order.getStatus() != OrderStatus.delivered || !order.restIsPacked()) {
      return;
    }
    long rest = order.getPieces().stream().filter(Piece::isInTheShop).count();
    orderSteps.to(order, OrderStatus.ready, who, Instant.now(), "The rest is packed");
    notificationService.notifyUser(order.getCustomer(), MessageKind.new_time, order, null, "The rest of your order is ready: " + order.getOrderNumber(),
        rest + (rest == 1 ? " piece." : " pieces.") + " Please choose when we bring it. This trip is free.");
    notificationService.notifyAdmins(MessageKind.ready, order, null, "The rest is ready: " + order.getOrderNumber(), rest + (rest == 1 ? " piece" : " pieces") + ". The customer chooses a time.");
  }

  private static Handover handover(LaundryOrder order, Stop visit, HandoverDirection direction, User shopPerson, int bagCount) {
    var handover = new Handover();
    handover.setOrder(order);
    handover.setStop(visit);
    handover.setDirection(direction);
    handover.setDeliveryMan(visit.getDeliveryMan());
    handover.setShopPerson(shopPerson);
    handover.setBagCount(bagCount);
    return handover;
  }

  private static ParcelResponse shown(LaundryOrder order, Money money, Integer bagCount) {
    boolean out = order.getStatus() == OrderStatus.out_for_delivery;
    Stop visit = order.visit(StopKind.delivery);
    User man = out ? order.parcelIsWith().orElseThrow() : visit.getDeliveryMan();
    return new ParcelResponse(order.getId(), order.getOrderNumber(), out, StopState.MISSED.contains(visit.getState()) || order.restNeedsTime(),
        order.restNeedsTime() ? (int) order.getPieces().stream().filter(Piece::isInTheShop).count() : order.piecesOf(visit).size(), visit.getDay(), visit.getWindow().getStartsAt().toString(),
        visit.getWindow().getEndsAt().toString(), man == null ? null : man.getFullName(), money.dueNow().max(BigDecimal.ZERO), order.isPayLater(),
        out ? bagCount : null, order.sameDayIsOpen(), order.getPieces().stream().filter(piece -> piece.getMark() == PieceMark.missing)
            .map(piece -> new ParcelResponse.Missing(piece.getTagNumber(), piece.getItem().getClothingType().getName())).toList());
  }

  private LaundryOrder lock(UUID id) {
    return orderRepository.findForUpdate(id).orElseThrow(() -> new NotFoundException("Order not found"));
  }
}
