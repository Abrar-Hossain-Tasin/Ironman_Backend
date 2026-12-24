package com.ironman.repository;

import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderStatus;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;

public interface LaundryOrderRepository
    extends JpaRepository<LaundryOrder, UUID>, JpaSpecificationExecutor<LaundryOrder> {

  /** Every method that changes an order begins here: the second of two people waits, and then sees what the first one did. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select o from LaundryOrder o where o.id = ?1")
  Optional<LaundryOrder> findForUpdate(UUID id);

  List<LaundryOrder> findByCustomerIdOrderByCreatedAtDesc(UUID customerId);

  List<LaundryOrder> findByStatusOrderByCreatedAtDesc(OrderStatus status);

  List<LaundryOrder> findAllByOrderByCreatedAtDesc();

  Optional<LaundryOrder> findByOrderNumber(String orderNumber);

  /** Asked last, because all bookings of a day wait for each other here until the one before is saved. */
  @Query(value = "select next_number('order')", nativeQuery = true)
  String nextNumber();

  // ── Aggregates for /admin/customers and /admin/reports/summary ───────────

  @Query("""
      select coalesce(sum(o.totalAmount), 0) from LaundryOrder o
      where o.customer.id = ?1 and o.status <> com.ironman.model.OrderStatus.cancelled""")
  BigDecimal sumTotalByCustomer(UUID customerId);

  interface OrdersOfAStatus {
    OrderStatus getStatus();

    long getOrders();

    BigDecimal getTotal();
  }

  @Query("""
      select o.status as status, count(o) as orders, sum(o.totalAmount) as total from LaundryOrder o
      where o.createdAt >= ?1 group by o.status""")
  List<OrdersOfAStatus> countByStatusSince(Instant from);

  @Query("select o.createdAt from LaundryOrder o where o.createdAt >= ?1")
  List<Instant> findMomentsSince(Instant from);

  interface OrdersOfACustomer {
    UUID getCustomer();

    long getOrders();

    BigDecimal getTotal();

    Instant getLastOrderAt();
  }

  /** The total is without the cancelled orders. */
  @Query("""
      select o.customer.id as customer, count(o) as orders, max(o.createdAt) as lastOrderAt,
             sum(case when o.status = com.ironman.model.OrderStatus.cancelled then 0 else o.totalAmount end) as total
      from LaundryOrder o where o.customer.id in ?1 group by o.customer.id""")
  List<OrdersOfACustomer> sumByCustomers(Collection<UUID> customers);
}
