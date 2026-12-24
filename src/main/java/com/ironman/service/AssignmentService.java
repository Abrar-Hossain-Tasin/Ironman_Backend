package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.order.AssignmentActionRequest;
import com.ironman.dto.order.AssignmentResponse;
import com.ironman.dto.order.BatchAssignmentActionRequest;
import com.ironman.dto.order.PickupReconcileRequest;
import com.ironman.model.AssignmentStatus;
import com.ironman.model.AssignmentType;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderAssignment;
import com.ironman.model.OrderItem;
import com.ironman.model.OrderStatus;
import com.ironman.model.User;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderAssignmentRepository;
import com.ironman.repository.OrderItemRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AssignmentService {
  private final PrincipalService principalService;
  private final OrderAssignmentRepository assignmentRepository;
  private final OrderService orderService;
  private final OrderItemRepository orderItemRepository;
  private final LaundryOrderRepository orderRepository;
  private final NotificationService notificationService;

  @Transactional(readOnly = true)
  public List<AssignmentResponse> mine() {
    return assignmentRepository.findByAssignedToIdOrderByAssignedAtDesc(principalService.currentUser().getId())
        .stream()
        // A finished stop goes away with the day, because it shows a customer's address.
        .filter(task -> !isStop(task) || OrderAccess.isOfToday(task))
        .map(AssignmentResponse::from)
        .toList();
  }

  @Transactional
  public AssignmentResponse accept(UUID id) {
    OrderAssignment assignment = myAssignment(id);
    if (assignment.getStatus() != AssignmentStatus.pending) {
      throw new BadRequestException("Only pending assignments can be accepted");
    }
    assignment.setStatus(AssignmentStatus.accepted);
    assignment.setAcceptedAt(Instant.now());
    return AssignmentResponse.from(assignmentRepository.save(assignment));
  }

  @Transactional
  public AssignmentResponse start(UUID id) {
    User actor = principalService.currentUser();
    OrderAssignment assignment = myAssignment(id);
    if (assignment.getStatus() != AssignmentStatus.accepted && assignment.getStatus() != AssignmentStatus.pending) {
      throw new BadRequestException("Assignment cannot be started");
    }
    assignment.setStatus(AssignmentStatus.in_progress);
    assignment = assignmentRepository.save(assignment);
    OrderStatus status = startStatus(assignment.getAssignmentType());
    if (assignment.getOrder().getStatus() != status) {
      orderService.updateStatus(assignment.getOrder(), status, actor.getFullName() + " started " + assignment.getAssignmentType().name(), actor);
    }
    return AssignmentResponse.from(assignment);
  }

  @Transactional
  public AssignmentResponse complete(UUID id, AssignmentActionRequest request) {
    User actor = principalService.currentUser();
    OrderAssignment assignment = completeOne(id, request);
    OrderStatus status = completionStatus(assignment.getAssignmentType());
    orderService.updateStatus(assignment.getOrder(), status, actor.getFullName() + " completed " + assignment.getAssignmentType().name(), actor);
    return AssignmentResponse.from(assignment);
  }

  /**
   * Mark a delivery assignment as failed (customer not home / wrong address /
   * refused, etc). Only valid for {@code delivery} assignments while the order
   * is {@code out_for_delivery} — anything else throws.
   *
   * <p>Flips the order status to {@link OrderStatus#delivery_failed} so admin
   * can either re-assign delivery or escalate to {@code returned}.
   */
  @Transactional
  public AssignmentResponse failDelivery(UUID id, String reason) {
    User actor = principalService.currentUser();
    OrderAssignment assignment = myAssignment(id);
    if (assignment.getAssignmentType() != AssignmentType.delivery) {
      throw new BadRequestException("Only delivery assignments can be marked failed");
    }
    if (assignment.getStatus() != AssignmentStatus.in_progress
        && assignment.getStatus() != AssignmentStatus.accepted) {
      throw new BadRequestException(
          "Only accepted/in-progress deliveries can be marked failed");
    }
    LaundryOrder order = assignment.getOrder();
    if (order.getStatus() != OrderStatus.out_for_delivery) {
      throw new BadRequestException(
          "Order must be out_for_delivery to mark a failed attempt. Current: "
              + order.getStatus());
    }

    assignment.setStatus(AssignmentStatus.rejected);
    assignment.setCompletedAt(Instant.now());
    String existing = assignment.getNotes();
    String trailer = (reason == null ? "" : "Failed: " + reason);
    assignment.setNotes(existing == null || existing.isBlank() ? trailer : existing + "\n" + trailer);
    assignmentRepository.save(assignment);

    orderService.updateStatus(
        order, OrderStatus.delivery_failed,
        actor.getFullName() + " could not complete delivery — " + reason, actor);

    notificationService.notifyUser(order.getCustomer(),
        "Delivery attempt failed — " + order.getOrderNumber(),
        "Our delivery agent couldn't complete delivery. Reason: " + reason
            + ". We'll be in touch to reschedule.",
        "delivery_failed", order.getId());
    notificationService.notifyAdmins(
        "Delivery failed — " + order.getOrderNumber(),
        actor.getFullName() + " marked delivery failed: " + reason,
        "delivery_failed_admin", order.getId());

    return AssignmentResponse.from(assignment);
  }

  @Transactional
  public List<AssignmentResponse> batchComplete(BatchAssignmentActionRequest request) {
    User actor = principalService.currentUser();
    List<AssignmentResponse> results = new ArrayList<>(request.assignmentIds().size());
    AssignmentActionRequest perItem = new AssignmentActionRequest(request.notes(), request.photoUrls());
    for (UUID id : request.assignmentIds()) {
      OrderAssignment assignment = completeOne(id, perItem);
      OrderStatus status = completionStatus(assignment.getAssignmentType());
      orderService.updateStatus(assignment.getOrder(), status,
          actor.getFullName() + " completed " + assignment.getAssignmentType().name(), actor);
      results.add(AssignmentResponse.from(assignment));
    }
    return results;
  }

  private OrderAssignment completeOne(UUID id, AssignmentActionRequest request) {
    OrderAssignment assignment = myAssignment(id);
    if (assignment.getStatus() != AssignmentStatus.in_progress && assignment.getStatus() != AssignmentStatus.accepted) {
      throw new BadRequestException("Assignment cannot be completed");
    }
    assignment.setStatus(AssignmentStatus.completed);
    assignment.setCompletedAt(Instant.now());
    if (request != null) {
      if (request.notes() != null) {
        assignment.setNotes(request.notes());
      }
      if (request.photoUrls() != null && !request.photoUrls().isEmpty()) {
        assignment.setPhotoUrls(String.join(",", request.photoUrls()));
      }
    }
    return assignmentRepository.save(assignment);
  }

  @Transactional
  public AssignmentResponse reconcilePickup(UUID assignmentId, PickupReconcileRequest request) {
    User actor = principalService.currentUser();
    OrderAssignment assignment = myAssignment(assignmentId);
    if (assignment.getAssignmentType() != AssignmentType.pickup) {
      throw new BadRequestException("Reconciliation is only for pickup assignments");
    }

    LaundryOrder order = assignment.getOrder();
    List<OrderItem> items = orderItemRepository.findByOrderId(order.getId());
    Map<UUID, OrderItem> byId = new HashMap<>();
    for (OrderItem item : items) {
      byId.put(item.getId(), item);
    }

    boolean discrepancy = false;
    BigDecimal newTotal = BigDecimal.ZERO;
    for (PickupReconcileRequest.ItemCount count : request.items()) {
      OrderItem item = byId.get(count.itemId());
      if (item == null) {
        throw new BadRequestException("Item " + count.itemId() + " not on this order");
      }
      item.setActualQuantity(count.actualQuantity());
      BigDecimal subtotal = item.getUnitPrice()
          .multiply(BigDecimal.valueOf(count.actualQuantity()));
      item.setSubtotal(subtotal);
      orderItemRepository.save(item);
      if (count.actualQuantity() != item.getQuantity()) {
        discrepancy = true;
      }
      newTotal = newTotal.add(subtotal);
    }

    BigDecimal discount = order.getDiscountAmount() == null
        ? BigDecimal.ZERO : order.getDiscountAmount();
    order.setTotalAmount(newTotal.subtract(discount).max(BigDecimal.ZERO));
    order.setUpdatedAt(Instant.now());
    orderRepository.save(order);

    boolean dirty = false;
    if (request.notes() != null && !request.notes().isBlank()) {
      assignment.setNotes(request.notes());
      dirty = true;
    }
    if (request.photoUrls() != null && !request.photoUrls().isEmpty()) {
      assignment.setPhotoUrls(String.join(",", request.photoUrls()));
      dirty = true;
    }
    if (dirty) {
      assignmentRepository.save(assignment);
    }

    if (discrepancy) {
      notificationService.notifyUser(order.getCustomer(),
          "Item count adjusted — " + order.getOrderNumber(),
          "Actual item counts have been recorded at pickup. Your total has been updated.",
          "pickup_reconciled", order.getId());
      notificationService.notifyAdmins(
          "Pickup count adjusted — " + order.getOrderNumber(),
          actor.getFullName() + " recorded a count mismatch during pickup.",
          "pickup_reconciled_admin", order.getId());
    }

    return AssignmentResponse.from(assignment);
  }

  private static boolean isStop(OrderAssignment task) {
    return task.getAssignmentType() == AssignmentType.pickup || task.getAssignmentType() == AssignmentType.delivery;
  }

  private OrderAssignment myAssignment(UUID id) {
    User user = principalService.currentUser();
    return assignmentRepository.findById(id)
        .filter(assignment -> assignment.getAssignedTo().getId().equals(user.getId()))
        .orElseThrow(() -> new NotFoundException("Assignment not found"));
  }

  private OrderStatus startStatus(AssignmentType type) {
    return switch (type) {
      case pickup -> OrderStatus.pickup_assigned;
      case delivery -> OrderStatus.out_for_delivery;
      case wash -> OrderStatus.in_wash;
      case iron -> OrderStatus.in_iron;
      case dry_clean -> OrderStatus.in_dry_clean;
    };
  }

  private OrderStatus completionStatus(AssignmentType type) {
    return switch (type) {
      case pickup -> OrderStatus.picked_up;
      case delivery -> OrderStatus.delivered;
      case wash -> OrderStatus.wash_complete;
      case iron -> OrderStatus.iron_complete;
      case dry_clean -> OrderStatus.dry_clean_complete;
    };
  }
}
