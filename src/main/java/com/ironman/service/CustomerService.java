package com.ironman.service;

import com.ironman.config.BadRequestException;
import com.ironman.config.NotFoundException;
import com.ironman.dto.claim.IssueResponse;
import com.ironman.dto.order.OrderResponse;
import com.ironman.dto.order.PlaceOrderRequest;
import com.ironman.dto.order.QuoteRequest;
import com.ironman.dto.order.QuoteResponse;
import com.ironman.dto.user.AddressRequest;
import com.ironman.dto.user.AddressResponse;
import com.ironman.dto.user.OpenCustomerRequest;
import com.ironman.dto.user.RenameRequest;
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
import java.util.EnumSet;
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
  private final MoneyService moneyService;
  private final UserRepository userRepository;
  private final LaundryOrderRepository orderRepository;
  private final OrderIssueRepository issueRepository;
  private final IssueService issueService;
  private final AddressRepository addressRepository;
  private final UserService userService;
  private final BookingService bookingService;
  private final HistoryService historyService;
  private final PrincipalService principalService;

  @Transactional(readOnly = true)
  public CustomerListResponse list(String query, int page, int size) {
    var users = userRepository.searchCustomers(query == null ? "" : query.trim(),
        PageRequest.of(Math.max(0, page), Math.max(1, Math.min(100, size))));
    List<UUID> ids = users.getContent().stream().map(User::getId).toList();
    Map<UUID, OrdersOfACustomer> orders = ids.isEmpty() ? Map.of() : orderRepository.sumByCustomers(ids).stream()
        .collect(Collectors.toMap(OrdersOfACustomer::getCustomer, Function.identity()));
    Map<UUID, Long> openIssues = ids.isEmpty() ? Map.of() : issueRepository.countsByCustomers(ids, EnumSet.of(IssueStatus.open, IssueStatus.in_review)).stream()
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

  /** For somebody who calls and is not known yet. The number is not proved, so nobody can sign in before a code by SMS. */
  @Transactional
  public CustomerDetailResponse open(OpenCustomerRequest request) {
    String phone = PhoneNumbers.required(request.phone());
    if (userRepository.findByPhone(phone).isPresent()) {
      throw new BadRequestException("This number already has an account. Please search for it.");
    }
    var customer = new User();
    customer.setFullName(request.fullName().trim());
    customer.setPhone(phone);
    customer.setCreatedBy(principalService.currentUser().getId());
    userRepository.saveAndFlush(customer);
    historyService.accountChanged(customer.getId(), "created", null, UserRole.customer, "Order by phone");
    return detail(customer.getId());
  }

  /** The new name stands on the page. The history says only that it changed, because an entry stays for ever. */
  @Transactional
  public CustomerDetailResponse rename(UUID id, RenameRequest request) {
    User customer = caller(id);
    if (!customer.getFullName().equals(request.fullName().trim())) {
      customer.setFullName(request.fullName().trim());
      userRepository.saveAndFlush(customer);
      historyService.accountChanged(id, "name", null, null, request.reason().trim());
    }
    return detail(id);
  }

  @Transactional
  public AddressResponse addAddress(UUID customer, AddressRequest request) {
    return userService.addAddress(caller(customer), request);
  }

  @Transactional(readOnly = true)
  public QuoteResponse quote(UUID customer, QuoteRequest request) {
    return bookingService.quote(request, caller(customer));
  }

  @Transactional
  public OrderResponse book(UUID customer, PlaceOrderRequest request) {
    return bookingService.book(request, caller(customer));
  }

  private User caller(UUID id) {
    return userRepository.findById(id).filter(found -> found.getRole() == UserRole.customer && found.isActive())
        .orElseThrow(() -> new NotFoundException("Customer not found"));
  }

  @Transactional(readOnly = true)
  public CustomerDetailResponse detail(UUID id) {
    User user = userRepository.findById(id).filter(found -> found.getRole() == UserRole.customer)
        .orElseThrow(() -> new NotFoundException("Customer not found"));
    List<OrderResponse> orders = moneyService.shown(orderRepository.findByCustomerIdOrderByCreatedAtDesc(id));
    List<IssueResponse> issues = issueRepository.findOfCustomer(id).stream().map(issueService::shown).toList();
    return new CustomerDetailResponse(user.getId(), user.getFullName(), user.getEmail(), user.getPhone(), user.isActive(),
        user.isEmailVerified(), user.getCreatedAt(),
        addressRepository.findByUserIdOrderByDefaultAddressDescCreatedAtDesc(id).stream().map(AddressResponse::from).toList(),
        orders.size(),
        orderRepository.sumTotalByCustomer(id),
        issues.stream().filter(issue -> issue.status() == IssueStatus.open || issue.status() == IssueStatus.in_review).count(),
        orders, issues);
  }
}
