package com.ironman.service;

import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderAssignment;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderAssignmentRepository;
import java.time.LocalDate;
import java.time.ZoneId;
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
  private static final ZoneId DHAKA = ZoneId.of("Asia/Dhaka");

  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final OrderAssignmentRepository assignmentRepository;

  public LaundryOrder load(UUID id) {
    User user = principalService.currentUser();
    return orderRepository.findById(id)
        .filter(order -> maySee(user, order))
        .orElseThrow(() -> new NotFoundException("Order not found"));
  }

  private boolean maySee(User user, LaundryOrder order) {
    if (user.getRole() == UserRole.customer) {
      return order.getCustomer().getId().equals(user.getId());
    }
    if (user.getRole() == UserRole.delivery_man) {
      return assignmentRepository.findByOrderIdAndAssignedToId(order.getId(), user.getId()).stream()
          .anyMatch(OrderAccess::isOfToday);
    }
    return Right.SEE_ALL_ORDERS.allows(user.getRole());
  }

  /** A delivery man sees phone number and address until the end of the day on which the task was finished. */
  static boolean isOfToday(OrderAssignment task) {
    return task.getCompletedAt() == null
        || !task.getCompletedAt().isBefore(LocalDate.now(DHAKA).atStartOfDay(DHAKA).toInstant());
  }
}
