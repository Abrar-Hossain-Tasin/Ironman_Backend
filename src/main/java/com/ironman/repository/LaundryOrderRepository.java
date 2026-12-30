package com.ironman.repository;

import com.ironman.model.OrderPart;
import com.ironman.model.LaundryOrder;
import com.ironman.model.OrderStatus;
import com.ironman.model.PartStep;
import com.ironman.model.PieceMark;
import jakarta.persistence.LockModeType;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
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

  Optional<LaundryOrder> findByOrderNumber(String orderNumber);

  List<LaundryOrder> findTop5ByOrderNumberEndingWithOrderByCreatedAtDesc(String end);

  /** The same booking once more, because its answer got lost on the way. */
  Optional<LaundryOrder> findByCustomerIdAndBookingKey(UUID customerId, UUID bookingKey);

  List<LaundryOrder> findByStatusOrderByPickedUpAt(OrderStatus status);

  List<LaundryOrder> findByStatusIn(Collection<OrderStatus> statuses);

  @Query("select distinct p.order from OrderPart p where p.step in ?1")
  List<LaundryOrder> findWithPartAt(PartStep... steps);

  @Query("select p from OrderPart p join fetch p.order where p.washedAt > ?1 or p.step in (com.ironman.model.PartStep.cleaning, com.ironman.model.PartStep.final_check) and p.stepSince > ?1")
  List<OrderPart> findPartsDoneSince(Instant since);

  @Query("select p from OrderPart p join fetch p.order where p.step = com.ironman.model.PartStep.ready and p.stepSince > ?1")
  List<OrderPart> findPartsReadySince(Instant since);

  @Query("select distinct p.order from OrderPart p where p.step = com.ironman.model.PartStep.ironing and p.ironer.id = ?1")
  List<LaundryOrder> findIronedBy(UUID ironer);

  @Query("""
      select o from LaundryOrder o join fetch o.customer where o.payLaterAskedAt is not null and o.payLaterAllowed is null
      and o.status not in (com.ironman.model.OrderStatus.closed, com.ironman.model.OrderStatus.cancelled) order by o.payLaterAskedAt""")
  List<LaundryOrder> findAskingToPayLater();

  /** With a piece that goes its own way, or that comes after the parcel. */
  @Query("""
      select distinct p.order from Piece p where p.acceptedAt is null and p.order.status not in (com.ironman.model.OrderStatus.closed, com.ironman.model.OrderStatus.cancelled)
      and (p.mark in ?1 or p.mark = com.ironman.model.PieceMark.refused or p.laterAgreedAt is not null and (p.mark is null or p.mark = com.ironman.model.PieceMark.refused))""")
  List<LaundryOrder> findWithSinglePieces(Collection<PieceMark> aside);

  /** With a piece that nobody finds. After 90 days nobody looks for it any more. */
  @Query("""
      select distinct p.order from Piece p where p.mark in (com.ironman.model.PieceMark.missing, com.ironman.model.PieceMark.lost) and p.missingSince > ?1
      and p.order.status <> com.ironman.model.OrderStatus.cancelled""")
  List<LaundryOrder> findWithMissingPieces(Instant since);

  /** The numbers of the orders with this service that still have to be finished, the earliest day first. */
  @Query("""
      select o.orderNumber from LaundryOrder o where o.status in ?2 and exists (select 1 from OrderItem i where i.order = o and i.serviceCategory.id = ?1)
      order by o.promisedDay, o.orderNumber""")
  List<String> findNotReadyWith(UUID service, Collection<OrderStatus> statuses);

  /** Promised for the day of the pickup. That day is over, and nobody has looked yet whether everything came back. */
  @Query("""
      select s.order.id from Stop s where s.kind = com.ironman.model.StopKind.delivery and s.tripNumber = 1 and s.day < ?1
      and s.order.sameDay = true and s.order.sameDayResult is null and s.order.pickedUpAt is not null and s.order.status <> com.ironman.model.OrderStatus.cancelled""")
  List<UUID> findSameDayPromisesBefore(LocalDate day);

  @Query("select p.order.id from OrderPart p where p.id = ?1")
  Optional<UUID> findIdOfPart(UUID part);

  @Query("select p.order.id from Piece p where p.id = ?1")
  Optional<UUID> findIdOfPiece(UUID piece);

  /** Orders in work with this number on their bag, the newest first. */
  @Query("""
      select o from LaundryOrder o where upper(o.bagNumber) = ?1 and o.status not in (com.ironman.model.OrderStatus.delivered, com.ironman.model.OrderStatus.closed, com.ironman.model.OrderStatus.cancelled)
      order by o.pickedUpAt desc""")
  List<LaundryOrder> findNewestWithBag(String bagNumber);

  /** The number of a bag belongs to one order until the bag is opened: the rule bag_number_in_use. */
  @Query("select o.id from LaundryOrder o where upper(o.bagNumber) = upper(?1) and o.status = ?2")
  Optional<UUID> findWithBag(String bagNumber, OrderStatus status);

  @Query("""
      select s.order from Stop s where s.deliveryMan.id = ?1 and s.kind = com.ironman.model.StopKind.pickup
      and s.state = com.ironman.model.StopState.done and s.order.status = ?2 order by s.finishedAt""")
  List<LaundryOrder> findCollectedBy(UUID deliveryMan, OrderStatus status);

  /** Nobody took these parcels, and this delivery man still has them. */
  @Query("""
      select distinct p.order from Piece p where p.deliveryStop.deliveryMan.id = ?1
      and p.deliveryStop.state in (com.ironman.model.StopState.nobody_home, com.ironman.model.StopState.not_paid)
      and p.order.status = com.ironman.model.OrderStatus.out_for_delivery""")
  List<LaundryOrder> findParcelsToBringBack(UUID deliveryMan);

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
