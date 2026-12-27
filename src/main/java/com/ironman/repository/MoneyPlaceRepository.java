package com.ironman.repository;

import com.ironman.model.LaundryOrder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.repository.Repository;

/** The views of V10: where every taka is, and the sums of a day. Nobody types them. */
public interface MoneyPlaceRepository extends Repository<LaundryOrder, UUID> {

  interface Place {
    String getPlace();

    UUID getPersonId();

    String getPerson();

    BigDecimal getAmount();
  }

  @NativeQuery("""
      select m.place, m.person_id as "personId", u.full_name as person, m.amount from money_places m left join users u on u.id = m.person_id
      where m.amount <> 0 order by m.place, u.full_name""")
  List<Place> places();

  @NativeQuery("select coalesce(sum(amount), 0) from money_places where place = ?1 and (cast(?2 as uuid) is null or person_id = cast(?2 as uuid))")
  BigDecimal at(String place, UUID person);

  interface Day {
    LocalDate getDay();

    boolean getFinal();

    BigDecimal getTakenIn();

    BigDecimal getRefunds();

    BigDecimal getWages();

    BigDecimal getSpent();
  }

  @NativeQuery("""
      select day, is_final as "final", taken_in as "takenIn", refunds, wages, spent from day_money where day between ?1 and ?2 order by day""")
  List<Day> days(LocalDate from, LocalDate until);

  /** Days before this one whose money is not closed yet. A day without any money needs no closing. */
  @NativeQuery("""
      select d.day from shop_days d where d.books_closed_at is null and d.day <= ?1
        and (exists (select 1 from payments p where p.business_day = d.day) or exists (select 1 from cash_envelopes e where e.business_day = d.day)
          or exists (select 1 from expenses x where x.business_day = d.day) or exists (select 1 from money_transfers t where t.business_day = d.day)
          or exists (select 1 from refunds r where r.business_day = d.day)) order by d.day""")
  List<LocalDate> openDays(LocalDate today);

  interface WithoutEnvelope {
    UUID getId();

    String getName();

    LocalDate getDay();

    BigDecimal getAmount();
  }

  /** Cash and change that is in nobody's envelope yet. */
  @NativeQuery("""
      select u.id, u.full_name as name, c.day, sum(c.amount) as amount from (
        select cash_holder_id as man, business_day as day, amount from payments where cash_holder_id is not null and envelope_id is null and struck_at is null
        union all
        select t.person_id, t.business_day, t.amount from money_transfers t where t.from_place = 'shop_cash' and t.to_place = 'delivery_man'
          and not exists (select 1 from cash_envelopes e where e.delivery_man_id = t.person_id and e.closed_at >= t.made_at)) c
      join users u on u.id = c.man where c.day <= ?1 group by u.id, u.full_name, c.day order by c.day, u.full_name""")
  List<WithoutEnvelope> withoutEnvelope(LocalDate today);

  interface Due {
    /** "brought": the customer has the clothes, also in a closed order whose payment was corrected later. "later": the owner allowed it. "in_work": the clothes are with us. */
    String getState();

    long getOrders();

    BigDecimal getAmount();
  }

  @NativeQuery("""
      select case when o.pay_later_allowed then 'later' when o.status in ('delivered', 'closed') then 'brought' else 'in_work' end as state, count(*) as orders, sum(m.due) as amount
      from orders o join order_money m on m.order_id = o.id where o.picked_up_at is not null and o.status <> 'cancelled' and m.due > 0 group by 1""")
  List<Due> due();

  /** Orders for which more was paid than they cost. */
  @NativeQuery("select o.id from orders o join order_money m on m.order_id = o.id where m.due < 0 order by o.updated_at")
  List<UUID> overpaid();
}
