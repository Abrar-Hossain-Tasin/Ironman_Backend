package com.ironman.service;

import com.ironman.config.NotFoundException;
import com.ironman.dto.shop.BagResponse;
import com.ironman.model.Handover;
import com.ironman.model.HandoverDirection;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderStatus;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.User;
import com.ironman.repository.HandoverRepository;
import com.ironman.repository.LaundryOrderRepository;
import java.util.List;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What happens to the clothes in the shop. */
@Service
@RequiredArgsConstructor
public class ShopFloorService {
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final HandoverRepository handoverRepository;
  private final OrderSteps orderSteps;
  private final NotificationService notificationService;

  @Transactional(readOnly = true)
  public List<BagResponse> bags() {
    return orderRepository.findByStatusOrderByPickedUpAt(OrderStatus.picked_up).stream().map(BagResponse::from).toList();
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
    notificationService.notifyUser(pickup.getDeliveryMan(), "Bag " + order.getBagNumber() + " received",
        me.getFullName() + " has it now. Order " + order.getOrderNumber() + ".", "bag", order.getId());
    return BagResponse.from(order);
  }
}
