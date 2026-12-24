package com.ironman.repository;

import com.ironman.dto.common.ReportSummaryResponse.TopService;
import com.ironman.model.OrderItem;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Limit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface OrderItemRepository extends JpaRepository<OrderItem, UUID> {
  /** Which services are booked most, in pieces. */
  @Query("""
      select new com.ironman.dto.common.ReportSummaryResponse$TopService(i.serviceCategory.name, sum(i.quantity)) from OrderItem i
      where i.order.createdAt >= ?1 and i.order.status <> com.ironman.model.OrderStatus.cancelled
      group by i.serviceCategory.name order by sum(i.quantity) desc""")
  List<TopService> findTopServicesSince(Instant from, Limit limit);
}
