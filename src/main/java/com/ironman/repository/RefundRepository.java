package com.ironman.repository;

import com.ironman.model.Refund;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

public interface RefundRepository extends JpaRepository<Refund, UUID> {
  @EntityGraph(attributePaths = {"order", "order.customer", "processedBy", "struckBy"})
  List<Refund> findByOrderIdOrderByRequestedAtDesc(UUID order);

  @EntityGraph(attributePaths = {"order", "order.customer", "processedBy", "struckBy"})
  List<Refund> findByRequestedAtGreaterThanEqualOrderByRequestedAtDesc(Instant from);

  @EntityGraph(attributePaths = {"order", "order.customer", "processedBy", "struckBy"})
  List<Refund> findByBusinessDayOrderByProcessedAtDesc(LocalDate day);
}
