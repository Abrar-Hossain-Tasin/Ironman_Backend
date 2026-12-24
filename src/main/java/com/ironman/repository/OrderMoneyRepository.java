package com.ironman.repository;

import com.ironman.model.LaundryOrder;
import java.math.BigDecimal;
import java.util.Collection;
import java.util.List;
import java.util.UUID;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.repository.Repository;

/** The view order_money. It adds up the payments, so nothing that is paid is stored twice. */
public interface OrderMoneyRepository extends Repository<LaundryOrder, UUID> {

  interface OrderMoney {
    UUID getId();

    BigDecimal getPaid();

    BigDecimal getUnchecked();

    BigDecimal getRefunded();

    BigDecimal getDue();
  }

  @NativeQuery("select order_id as id, paid, not_checked as unchecked, refunded, due from order_money where order_id in ?1")
  List<OrderMoney> find(Collection<UUID> orders);

  /** 48 hours after the delivery, if everything is paid, checked and answered. The database asks for the same: check_closing. */
  @NativeQuery("""
      select o.id from orders o join shop_settings s on s.version = o.settings_version join order_money m on m.order_id = o.id
      where o.status = 'delivered' and o.delivered_at + make_interval(hours => s.claim_hours) <= now() and m.due = 0 and m.not_checked = 0
        and not exists (select 1 from order_issues i where i.order_id = o.id and i.status in ('open', 'in_review'))
        and not exists (select 1 from piece_places p where p.order_id = o.id and p.place not in ('with_customer', 'lost', 'not_handed_over'))
      order by o.id""")
  List<UUID> findReadyToClose();
}
