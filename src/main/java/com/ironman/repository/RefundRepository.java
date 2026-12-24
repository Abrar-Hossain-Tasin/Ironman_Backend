package com.ironman.repository;

import com.ironman.model.Refund;
import com.ironman.model.RefundStatus;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface RefundRepository extends JpaRepository<Refund, UUID> {
  List<Refund> findByOrderIdOrderByRequestedAtDesc(UUID orderId);

  List<Refund> findAllByOrderByRequestedAtDesc();

  default BigDecimal totalProcessedForOrder(UUID orderId) {
    return totalForOrder(orderId, RefundStatus.processed);
  }

  @Query("select coalesce(sum(r.amount), 0) from Refund r where r.order.id = ?1 and r.status = ?2")
  BigDecimal totalForOrder(UUID orderId, RefundStatus status);

  /** Refunds for any of these orders. Used by the customer-detail envelope. */
  List<Refund> findByOrderIdInOrderByRequestedAtDesc(Collection<UUID> orderIds);

  default BigDecimal sumProcessedBetween(Instant from, Instant to) {
    return sumBetween(RefundStatus.processed, from, to);
  }

  @Query(
      "select coalesce(sum(r.amount), 0) from Refund r "
          + "where r.status = ?1 and r.processedAt >= ?2 and r.processedAt < ?3")
  BigDecimal sumBetween(RefundStatus status, Instant from, Instant to);
}
