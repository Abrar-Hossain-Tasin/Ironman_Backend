package com.ironman.repository;

import com.ironman.model.ShopDay;
import java.time.LocalDate;
import java.util.List;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

public interface ShopDayRepository extends JpaRepository<ShopDay, LocalDate> {
  List<ShopDay> findByDayBetween(LocalDate first, LocalDate last);

  interface PiecesOfADay {
    LocalDate getDay();

    long getPieces();
  }

  /** Counted like the database does it, when an order is booked: the rule day_is_full. */
  @Query("""
      select i.order.promisedDay as day, sum(i.quantity) as pieces from OrderItem i
      where i.order.promisedDay between ?1 and ?2 and i.order.status <> com.ironman.model.OrderStatus.cancelled
      group by i.order.promisedDay""")
  List<PiecesOfADay> findBookedPieces(LocalDate first, LocalDate last);
}
