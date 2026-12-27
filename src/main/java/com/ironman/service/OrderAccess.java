package com.ironman.service;

import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.model.LaundryOrder;
import com.ironman.model.StopState;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.StopRepository;
import java.util.Optional;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

/**
 * The second check after the {@link Right}: whose order it is. Every order that a person asks for is
 * loaded here. Somebody else's order gets the same answer as one that does not exist.
 */
@Component
@RequiredArgsConstructor
public class OrderAccess {
  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final StopRepository stopRepository;

  public LaundryOrder load(UUID id) {
    return checked(orderRepository.findById(id));
  }

  /** The first line of every method that changes an order. */
  public LaundryOrder loadForUpdate(UUID id) {
    return checked(orderRepository.findForUpdate(id));
  }

  private LaundryOrder checked(Optional<LaundryOrder> found) {
    User user = principalService.currentUser();
    return found.filter(order -> maySee(user, order)).orElseThrow(() -> new NotFoundException("Order not found"));
  }

  private boolean maySee(User user, LaundryOrder order) {
    if (user.getRole() == UserRole.customer) {
      return order.getCustomer().getId().equals(user.getId());
    }
    if (principalService.may(Right.SEE_ALL_ORDERS)) {
      return true;
    }
    if (principalService.may(Right.DELIVER)) {
      // He sees phone number and address until the end of the day on which his visit was over
      return stopRepository.isWith(order.getId(), user.getId(), StopState.NOT_FINISHED, ShopTime.startOf(ShopTime.today()));
    }
    return false;
  }
}
