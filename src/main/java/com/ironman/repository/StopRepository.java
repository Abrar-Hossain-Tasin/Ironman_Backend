package com.ironman.repository;

import com.ironman.dto.order.OpenDayResponse;
import com.ironman.model.Stop;
import com.ironman.model.StopKind;
import com.ironman.model.StopState;
import java.time.Instant;
import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface StopRepository extends JpaRepository<Stop, UUID> {

  interface TakenPlaces {
    LocalDate getDay();

    int getWindow();

    long getTaken();
  }

  /** Counted like the database does it, when a visit is booked: the rule window_is_full. */
  @Query("""
      select s.day as day, s.window.id as window, count(s) as taken from Stop s
      where s.day between ?1 and ?2 and s.state <> com.ironman.model.StopState.cancelled group by s.day, s.window.id""")
  List<TakenPlaces> findTakenPlaces(LocalDate first, LocalDate last);

  @EntityGraph(attributePaths = {"order", "order.customer", "area", "window", "deliveryMan"})
  @Query("""
      select s from Stop s where s.day = ?1 and s.state <> com.ironman.model.StopState.cancelled
      order by s.window.startsAt, s.area.displayOrder, s.area.name, s.order.orderNumber, s.kind""")
  List<Stop> findOfDay(LocalDate day);

  /** The days after this one with visits that nobody has yet. */
  @Query("""
      select new com.ironman.dto.order.OpenDayResponse(s.day, count(s)) from Stop s where s.day > ?1 and s.state = com.ironman.model.StopState.open
      group by s.day order by s.day""")
  List<OpenDayResponse> findDaysWithoutAMan(LocalDate today);

  /** Visits of days that are over, and nobody has finished them. */
  @EntityGraph(attributePaths = {"order", "order.customer", "area", "window", "deliveryMan"})
  @Query("select s from Stop s where s.day < ?1 and s.state in ?2 order by s.day, s.window.startsAt, s.order.orderNumber")
  List<Stop> findLeftOver(LocalDate today, Collection<StopState> notFinished);

  /** Clothes that are ready and come back on this day, and it is known who brings them. */
  @EntityGraph(attributePaths = {"order", "order.customer", "window", "deliveryMan"})
  @Query("""
      select s from Stop s where s.day = ?1 and s.kind = com.ironman.model.StopKind.delivery and s.state = com.ironman.model.StopState.planned
      and s.order.status = com.ironman.model.OrderStatus.delivery_planned order by s.window.startsAt, s.order.orderNumber""")
  List<Stop> findPlannedReturns(LocalDate day);

  Optional<Stop> findFirstByOrderIdAndDeliveryManIdAndStateIn(UUID order, UUID deliveryMan, Collection<StopState> states);

  /** Who brought it. */
  Optional<Stop> findFirstByOrderIdAndKindAndStateOrderByTripNumberDesc(UUID order, StopKind kind, StopState state);

  /** What a delivery man has to do between two days, and what he has finished since a moment. */
  @EntityGraph(attributePaths = {"order", "area", "window", "deliveryMan"})
  @Query("""
      select s from Stop s where s.deliveryMan.id = ?1 and s.state <> com.ironman.model.StopState.cancelled
      and (s.day between ?2 and ?3 and s.state in ?4 or s.finishedAt >= ?5)
      order by s.day, s.window.startsAt, s.area.displayOrder, s.area.name, s.order.orderNumber, s.kind""")
  List<Stop> findOfDeliveryMan(UUID deliveryMan, LocalDate from, LocalDate to, Collection<StopState> notFinished, Instant since);

  /** The one that he went to last. */
  Optional<Stop> findFirstByDeliveryManIdAndStateInOrderByOnTheWayAtDesc(UUID deliveryMan, Collection<StopState> states);

  /** What he had to do on a day, and what he did on it. */
  @EntityGraph(attributePaths = {"order", "area", "window"})
  @Query("""
      select s from Stop s where s.deliveryMan.id = ?1 and s.state <> com.ironman.model.StopState.cancelled
      and (s.day = ?2 or s.arrivedAt >= ?3 and s.arrivedAt < ?4) order by s.arrivedAt, s.window.startsAt""")
  List<Stop> findDayOf(UUID deliveryMan, LocalDate day, Instant from, Instant until);

  @Query("select s.id from Stop s where s.deliveryMan.id = ?1 and s.state = ?2 order by s.order.id")
  List<UUID> findIdsByDeliveryManIdAndState(UUID deliveryMan, StopState state);

  @Query("select s.id from Stop s where s.deliveryMan.id = ?1 and s.state in ?2 order by s.order.id")
  List<UUID> findIdsByDeliveryManIdAndStateIn(UUID deliveryMan, Collection<StopState> states);

  long countByDeliveryManIdAndStateInAndDayLessThanEqual(UUID deliveryMan, Collection<StopState> states, LocalDate day);

  @Query("select distinct s.order.id from Stop s where s.id in ?1 order by s.order.id")
  List<UUID> findOrdersOf(Collection<UUID> stops);

  /** A delivery man may see an order while he has a visit of it, and until the end of the day on which it was finished. */
  @Query("""
      select count(s) > 0 from Stop s where s.order.id = ?1 and s.deliveryMan.id = ?2
      and (s.state in ?3 or (s.finishedAt >= ?4 and s.state <> com.ironman.model.StopState.cancelled))""")
  boolean isWith(UUID order, UUID deliveryMan, Collection<StopState> notFinished, Instant since);
}
