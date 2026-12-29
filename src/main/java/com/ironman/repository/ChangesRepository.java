package com.ironman.repository;

import com.ironman.model.ChangeLogEntry;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.NativeQuery;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

/**
 * Who changed what, from the view "all_changes". It puts change_log and the tables that are their own history together. For the numbers
 * of the shop it knows only the version, so they come from "settings_changes".
 */
public interface ChangesRepository extends Repository<ChangeLogEntry, Long> {
  interface Change {
    Instant getAt();

    String getPerson();

    String getSubject();

    String getAbout();

    String getWhat();

    UUID getOrderId();

    String getOrderNumber();

    String getOldValue();

    String getNewValue();

    String getReason();
  }

  String CHANGES = """
      select a.changed_at as at, u.full_name as person, a.subject, a.about, a.what, a.order_id as "orderId", o.order_number as "orderNumber",
        a.old_value as "oldValue", a.new_value as "newValue", a.reason
      """;
  String FROM = "from (select * from all_changes where subject <> 'settings' union all select * from settings_changes) a left join users u on u.id = a.changed_by left join orders o on o.id = a.order_id ";
  String WHERE = """
      where a.changed_at >= :from and a.changed_at < :until and (:accounts or a.subject not in ('account', 'role')) and (:subject = '' or a.subject = :subject)
        and (:text = '' or concat_ws(' ', u.full_name, a.subject, a.about, a.what, o.order_number, a.old_value, a.new_value, a.reason,
          (select string_agg(n.name_bn, ' ') from (select name, name_bn from clothing_types union all select name, name_bn from service_categories
            union all select name, name_bn from areas) n where n.name = any(string_to_array(a.about, ', ')))) ilike :text)
      """;

  /**
   * @param accounts false: without the changes of accounts and roles
   * @param text     with % around it, or empty. Clothes, services and areas are found by their Bangla name too
   */
  @NativeQuery(value = CHANGES + FROM + WHERE + " order by a.changed_at desc", countQuery = "select count(*) " + FROM + WHERE)
  Page<Change> search(@Param("from") Instant from, @Param("until") Instant until, @Param("accounts") boolean accounts, @Param("subject") String subject,
      @Param("text") String text, Pageable page);

  @NativeQuery(CHANGES + FROM + " where a.order_id = :order order by a.changed_at")
  List<Change> findOfOrder(@Param("order") UUID order);
}
