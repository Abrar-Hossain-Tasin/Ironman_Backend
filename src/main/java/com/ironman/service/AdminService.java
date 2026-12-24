package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.config.Right;
import com.ironman.dto.order.AssignmentRequest;
import com.ironman.dto.order.AssignmentResponse;
import com.ironman.dto.user.UserSummary;
import com.ironman.model.AssignmentType;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderAssignment;
import com.ironman.model.OrderStatus;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.OrderAssignmentRepository;
import com.ironman.repository.UserRepository;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
@RequiredArgsConstructor
public class AdminService {

  private final PrincipalService principalService;
  private final UserRepository userRepository;
  private final LaundryOrderRepository orderRepository;
  private final OrderAssignmentRepository assignmentRepository;
  private final NotificationService notificationService;
  private final OrderService orderService;
  private final EmailService emailService;   // ← NEW

  @Transactional
  public AssignmentResponse assign(UUID orderId, AssignmentRequest request) {
    User admin = principalService.currentUser();
    LaundryOrder order = orderRepository.findById(orderId)
            .orElseThrow(() -> new NotFoundException("Order not found"));
    User staff = userRepository.findById(request.assignedTo())
            .orElseThrow(() -> new NotFoundException("Staff not found"));
    validateStaffRole(request.assignmentType(), staff.getRole());
    if (!staff.isActive()) {
      throw new BadRequestException("The account of " + staff.getFullName() + " is switched off.");
    }

    // ── FIX: pickup only allowed after admin confirms the order ───────────────
    if (request.assignmentType() == AssignmentType.pickup) {
      if (order.getStatus() == OrderStatus.pending) {
        throw new BadRequestException(
                "Please confirm the order before assigning a pickup agent.");
      }
      if (order.getStatus() != OrderStatus.confirmed) {
        throw new BadRequestException(
                "Pickup can only be assigned when order is 'confirmed'. " +
                        "Current status: " + order.getStatus());
      }
    }

    // ── delivery only after order is ready ────────────────────────────────────
    if (request.assignmentType() == AssignmentType.delivery
            && order.getStatus() != OrderStatus.ready) {
      throw new BadRequestException(
              "Delivery can only be assigned when order is 'ready'. " +
                      "Current status: " + order.getStatus());
    }

    var assignment = new OrderAssignment();
    assignment.setOrder(order);
    assignment.setAssignedTo(staff);
    assignment.setAssignmentType(request.assignmentType());
    assignment.setAssignedBy(admin);
    assignment.setNotes(request.notes());
    assignment = assignmentRepository.save(assignment);

    if (request.assignmentType() == AssignmentType.pickup) {
      orderService.updateStatus(order, OrderStatus.pickup_assigned,
              staff.getFullName() + " is coming to pickup", admin);
    }
    if (request.assignmentType() == AssignmentType.delivery) {
      orderService.updateStatus(order, OrderStatus.delivery_assigned,
              staff.getFullName() + " will deliver soon", admin);
    }

    // In-app notification
    notificationService.notifyUser(staff,
            "New assignment",
            "You have a " + request.assignmentType().name().replace('_', ' ')
                    + " task for " + order.getOrderNumber(),
            "assignment", assignment.getId());

    // Rich email directly to the staff member
    emailService.sendStaffAssignment(
            staff.getEmail(), staff.getFullName(),
            request.assignmentType().name().replace('_', ' '),
            order.getOrderNumber(), request.notes());

    return AssignmentResponse.from(assignment);
  }

  @Transactional(readOnly = true)
  public List<AssignmentResponse> assignments() {
    return assignmentRepository.findAllByOrderByAssignedAtDesc()
            .stream().map(AssignmentResponse::from).toList();
  }

  @Transactional(readOnly = true)
  public List<UserSummary> staff(UserRole role) {
    boolean withAdmins = Right.ADMIN_ACCOUNTS.allows(principalService.currentUser().getRole());
    var roles = Stream.of(UserRole.values())
            .filter(any -> any != UserRole.customer && (withAdmins || !any.isAdmin()))
            .filter(any -> role == null || any == role)
            .toList();
    return userRepository.findByRoleInOrderByFullName(roles)
            .stream().map(UserSummary::from).toList();
  }

  private void validateStaffRole(AssignmentType type, UserRole role) {
    boolean valid = switch (type) {
      case pickup, delivery -> role == UserRole.delivery_man;
      case wash   -> role == UserRole.shift_lead;
      case iron   -> role == UserRole.ironer || role == UserRole.shift_lead;
      case dry_clean -> role == UserRole.stain_expert || role == UserRole.shift_lead;
    };
    if (!valid) throw new BadRequestException(
            "Staff role " + role + " cannot handle assignment type " + type);
  }
}
