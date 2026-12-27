package com.ironman.dto.common;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Single envelope feeding the admin dashboard. All aggregates are computed
 * server-side over the requested window. Two daily series let the UI draw
 * sparklines without further round-trips.
 */
public record ReportSummaryResponse(
    int windowDays,
    long orderCount,
    long deliveredCount,
    long failedCount,
    Double deliverySuccessPct,
    BigDecimal grossRevenue,
    BigDecimal refundedAmount,
    BigDecimal netRevenue,
    BigDecimal spent,
    BigDecimal wages,
    BigDecimal notChecked,
    BigDecimal missingCash,
    BigDecimal averageOrderValue,
    List<TopService> topServices,
    List<CollectorRow> topCollectors,
    List<DailyBucket> daily
) {
  /** For the operations admin, who plans the work but does not check the money. */
  public ReportSummaryResponse withoutMoney() {
    return new ReportSummaryResponse(windowDays, orderCount, deliveredCount, failedCount, deliverySuccessPct,
        null, null, null, null, null, null, null, null, topServices, List.of(),
        daily.stream().map(day -> new DailyBucket(day.date(), day.orders(), null)).toList());
  }

  public record TopService(String name, long quantity) {}
  public record CollectorRow(String name, BigDecimal total, long count) {}
  public record DailyBucket(LocalDate date, long orders, BigDecimal revenue) {}
}
