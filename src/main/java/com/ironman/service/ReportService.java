package com.ironman.service;

import com.ironman.config.Right;
import com.ironman.config.ShopTime;
import com.ironman.dto.common.ReportSummaryResponse;
import com.ironman.dto.common.ReportSummaryResponse.DailyBucket;
import com.ironman.dto.common.ReportSummaryResponse.TopService;
import com.ironman.model.OrderStatus;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.LaundryOrderRepository.OrdersOfAStatus;
import com.ironman.repository.OrderItemRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Limit;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** The sums of the dashboard and of the report page. */
@Service
@RequiredArgsConstructor
public class ReportService {
  private static final Set<OrderStatus> BROUGHT = EnumSet.of(OrderStatus.delivered, OrderStatus.closed);

  private final PrincipalService principalService;
  private final LaundryOrderRepository orderRepository;
  private final OrderItemRepository orderItemRepository;

  @Transactional(readOnly = true)
  public ReportSummaryResponse summary(int windowDays) {
    int days = Math.max(1, Math.min(365, windowDays));
    LocalDate today = ShopTime.today();
    LocalDate firstDay = today.minusDays(days - 1L);
    Instant from = ShopTime.startOf(firstDay);

    List<OrdersOfAStatus> orders = orderRepository.countByStatusSince(from);
    long all = count(orders, EnumSet.allOf(OrderStatus.class));
    long brought = count(orders, BROUGHT);
    long cancelled = count(orders, EnumSet.of(OrderStatus.cancelled));
    long finished = brought + cancelled;
    BigDecimal booked = orders.stream().filter(row -> row.getStatus() != OrderStatus.cancelled).map(OrdersOfAStatus::getTotal)
        .reduce(BigDecimal.ZERO, BigDecimal::add);

    Map<LocalDate, Long> perDay = orderRepository.findMomentsSince(from).stream()
        .collect(Collectors.groupingBy(ShopTime::dayOf, Collectors.counting()));
    List<DailyBucket> daily = firstDay.datesUntil(today.plusDays(1))
        .map(day -> new DailyBucket(day, perDay.getOrDefault(day, 0L), BigDecimal.ZERO)).toList();
    List<TopService> topServices = orderItemRepository.findTopServicesSince(from, Limit.of(5));

    // The money comes back with the payments
    var summary = new ReportSummaryResponse(days, all, brought, cancelled, finished == 0 ? null : brought * 100.0 / finished,
        BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
        all == cancelled ? BigDecimal.ZERO : booked.divide(BigDecimal.valueOf(all - cancelled), 0, RoundingMode.HALF_UP),
        topServices, List.of(), daily);
    return Right.CHECK_PAYMENTS.allows(principalService.currentUser().getRole()) ? summary : summary.withoutMoney();
  }

  private static long count(List<OrdersOfAStatus> orders, Set<OrderStatus> wanted) {
    return orders.stream().filter(row -> wanted.contains(row.getStatus())).mapToLong(OrdersOfAStatus::getOrders).sum();
  }
}
