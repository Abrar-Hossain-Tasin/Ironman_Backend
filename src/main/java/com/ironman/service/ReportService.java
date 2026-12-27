package com.ironman.service;

import com.ironman.config.Right;
import com.ironman.dto.money.CashOfficeResponse;
import com.ironman.config.ShopTime;
import com.ironman.dto.common.ReportSummaryResponse;
import com.ironman.dto.common.ReportSummaryResponse.CollectorRow;
import com.ironman.dto.common.ReportSummaryResponse.DailyBucket;
import com.ironman.dto.common.ReportSummaryResponse.TopService;
import com.ironman.model.OrderStatus;
import com.ironman.repository.LaundryOrderRepository;
import com.ironman.repository.LaundryOrderRepository.OrdersOfAStatus;
import com.ironman.repository.MoneyPlaceRepository;
import com.ironman.repository.OrderItemRepository;
import com.ironman.repository.PaymentRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Instant;
import java.time.LocalDate;
import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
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
  private final PaymentRepository paymentRepository;
  private final MoneyPlaceRepository placeRepository;
  private final CashService cashService;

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
    Map<LocalDate, BigDecimal> income = paymentRepository.sumByDaySince(firstDay).stream()
        .collect(Collectors.toMap(PaymentRepository.MoneyOfADay::getDay, PaymentRepository.MoneyOfADay::getTotal));
    BigDecimal received = income.values().stream().reduce(BigDecimal.ZERO, BigDecimal::add);
    List<DailyBucket> daily = firstDay.datesUntil(today.plusDays(1))
        .map(day -> new DailyBucket(day, perDay.getOrDefault(day, 0L), income.getOrDefault(day, BigDecimal.ZERO))).toList();
    List<TopService> topServices = orderItemRepository.findTopServicesSince(from, Limit.of(5));
    List<CollectorRow> collectors = paymentRepository.sumCashByPersonSince(firstDay, Limit.of(5)).stream()
        .map(row -> new CollectorRow(row.getName(), row.getTotal(), row.getCount())).toList();
    List<MoneyPlaceRepository.Day> money = placeRepository.days(firstDay, today);
    BigDecimal refunds = sum(money, MoneyPlaceRepository.Day::getRefunds);
    var summary = new ReportSummaryResponse(days, all, brought, cancelled, finished == 0 ? null : brought * 100.0 / finished,
        received, refunds, received.subtract(refunds), sum(money, MoneyPlaceRepository.Day::getSpent),
        sum(money, MoneyPlaceRepository.Day::getWages), paymentRepository.sumToCheck(),
        cashService.men().stream().map(CashOfficeResponse.Man::before).filter(before -> before.signum() > 0).reduce(BigDecimal.ZERO, BigDecimal::add),
        all == cancelled ? BigDecimal.ZERO : booked.divide(BigDecimal.valueOf(all - cancelled), 0, RoundingMode.HALF_UP),
        topServices, collectors, daily);
    return principalService.may(Right.CHECK_PAYMENTS) ? summary : summary.withoutMoney();
  }

  private static BigDecimal sum(List<MoneyPlaceRepository.Day> days, Function<MoneyPlaceRepository.Day, BigDecimal> what) {
    return days.stream().map(what).reduce(BigDecimal.ZERO, BigDecimal::add);
  }

  private static long count(List<OrdersOfAStatus> orders, Set<OrderStatus> wanted) {
    return orders.stream().filter(row -> wanted.contains(row.getStatus())).mapToLong(OrdersOfAStatus::getOrders).sum();
  }
}
