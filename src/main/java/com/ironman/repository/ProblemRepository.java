package com.ironman.repository;

import com.ironman.model.LaundryOrder;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.repository.Repository;

/** Everything that needs somebody, from the view "problems". Nothing is typed there: a problem is gone when its reason is gone. */
public interface ProblemRepository extends Repository<LaundryOrder, UUID> {
  interface Problem {
    String getKind();

    UUID getOrderId();

    String getOrderNumber();

    String getCustomer();

    String getPhone();

    String getPiece();

    String getPerson();

    String getPersonRole();

    Instant getSince();

    BigDecimal getAmount();
  }

  @NativeQuery("""
      select p.kind, p.order_id as "orderId", o.order_number as "orderNumber", c.full_name as customer, c.phone,
        (select t.name || ', ' || s.name from pieces x join order_items i on i.id = x.order_item_id join clothing_types t on t.id = i.clothing_type_id
          join service_categories s on s.id = i.service_category_id where x.id = p.piece_id) as piece,
        w.full_name as person, w.role as "personRole", p.since, p.amount
      from problems p left join orders o on o.id = p.order_id left join users c on c.id = o.customer_id left join users w on w.id = p.person_id
      where p.kind <> 'asks_pay_later' or exists (select 1 from order_money m where m.order_id = p.order_id and m.due > 0)
      order by p.since""")
  List<Problem> findAll();
}
