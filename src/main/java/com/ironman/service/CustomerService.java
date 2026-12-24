package com.ironman.service;

import com.ironman.config.NotFoundException;
import com.ironman.dto.order.IssueResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.user.AddressResponse;
import com.ironman.dto.user.CustomerDetailResponse;
import com.ironman.dto.user.CustomerListResponse;
import com.ironman.dto.user.CustomerSummary;
import com.ironman.model.IssueStatus;
import com.ironman.model.User;
import com.ironman.model.UserRole;
import com.ironman.repository.AddressRepository;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.LaundryOrderRepository.OrdersOfACustomer;
import com.ironman.repository.OrderIssueRepository;
import com.ironman.repository.UserRepository;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The customers, for the office: a list with sums, and everything about one of them in one answer. */
@Service
@RequiredArgsConstructor
public class CustomerService {
  private final PrincipalService principalService;
  private final UserRepository userRepository;
  private final LaundryOrderRepository orderRepository;
  private final OrderIssueRepository issueRepository;
  private final AddressRepository addressRepository;

  @Transactional(readOnly = true)
  public CustomerListResponse list(String query, int page, int size) {
    var users = userRepository.searchCustomers(query == null ? "" : query.trim(),
        PageRequest.of(Math.max(0, page), Math.max(1, Math.min(100, size))));
    List<UUID> ids = users.getContent().stream().map(User::getId).toList();
    Map<UUID, OrdersOfACustomer> orders = ids.isEmpty() ? Map.of() : orderRepository.sumByCustomers(ids).stream()
        .collect(Collectors.toMap(OrdersOfACustomer::getCustomer, Function.identity()));
    Map<UUID, Long> openIssues = ids.isEmpty() ? Map.of() : issueRepository.openIssueCountsByReporters(ids).stream()
        .collect(Collectors.toMap(row -> (UUID) row[0], row -> ((Number) row[1]).longValue()));

    var rows = users.getContent().stream().map(user -> {
      OrdersOfACustomer sums = orders.get(user.getId());
      return new CustomerSummary(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.isActive(),
          user.isEmailVerified(), user.getCreatedAt(),
          sums == null ? 0 : sums.getOrders(),
          sums == null ? BigDecimal.ZERO : sums.getTotal(),
          openIssues.getOrDefault(user.getId(), 0L),
          sums == null ? null : sums.getLastOrderAt());
    }).toList();
    return new CustomerListResponse(rows, users.getNumber(), users.getSize(), users.getTotalElements(), users.getTotalPages());
  }

  @Transactional(readOnly = true)
  public CustomerDetailResponse detail(UUID id) {
    User user = userRepository.findById(id).filter(found -> found.getRole() == UserRole.customer)
        .orElseThrow(() -> new NotFoundException("Customer not found"));
    UserRole viewer = principalService.currentUser().getRole();
    List<OrderResponse> orders = orderRepository.findByCustomerIdOrderByCreatedAtDesc(id).stream()
        .map(order -> OrderResponse.from(order, viewer)).toList();
    List<IssueResponse> issues = issueRepository.findByReportedByIdOrderByCreatedAtDesc(id).stream().map(IssueResponse::from).toList();
    return new CustomerDetailResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.isActive(),
        user.isEmailVerified(), user.getCreatedAt(),
        addressRepository.findByUserIdOrderByDefaultAddressDescCreatedAtDesc(id).stream().map(AddressResponse::from).toList(),
        orders.size(),
        orderRepository.sumTotalByCustomer(id),
        issues.stream().filter(issue -> issue.status() == IssueStatus.open || issue.status() == IssueStatus.in_review).count(),
        orders, issues);
  }
}
