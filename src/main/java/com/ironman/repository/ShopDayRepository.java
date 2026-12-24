package com.ironman.repository;

import com.ironman.model.ShopDay;
import jakarta.persistence.LockModeType;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.jpa.repository.Query;

public interface ShopDayRepository extends JpaRepository<ShopDay, LocalDate> {
  List<ShopDay> findByDayBetween(LocalDate first, LocalDate last);

  /** The database makes a day when the first order or visit needs it. Here somebody needs it earlier. */
  @NativeQuery("select cast(open_day(?1) as text)")
  String open(LocalDate day);

  /** Who writes about money waits here. */
  @Lock(LockModeType.PESSIMISTIC_WRITE)
  @Query("select d from ShopDay d where d.day = ?1")
  Optional<ShopDay> findForUpdate(LocalDate day);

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
