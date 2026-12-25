-- V12__changes_and_delete_account.sql: who changed what, and a customer who leaves. Part 7

set search_path to app;

-- Who changed what. Tables that are their own history are read directly, the rest comes from change_log.
-- about: the name of what was changed, if it is not an order. A customer who left has the name '-'.
create view all_changes as
select c.changed_at, c.changed_by, c.subject,
  case c.subject
    when 'account' then (select u.full_name from users u where u.id = c.subject_id::uuid)
    when 'service' then (select s.name from service_categories s where s.id = c.subject_id::uuid)
    when 'cloth_type' then (select t.name from clothing_types t where t.id = c.subject_id::uuid)
    when 'area' then (select a.name from areas a where a.id = c.subject_id::uuid)
    when 'day' then c.subject_id
    when 'window' then (select to_char(w.starts_at, 'HH24:MI') || '-' || to_char(w.ends_at, 'HH24:MI') from time_windows w where w.id = c.subject_id::integer)
  end as about, c.what, c.order_id, c.old_value, c.new_value, c.reason
from change_log c
union all
select p.effective_from, p.set_by_admin_id, 'price', s.name || ', ' || c.name, 'price', null,
  lag(p.price) over (partition by p.service_category_id, p.clothing_type_id order by p.effective_from)::text, p.price::text, p.reason
from service_pricing p join service_categories s on s.id = p.service_category_id join clothing_types c on c.id = p.clothing_type_id
union all
select changed_at, changed_by, 'settings', 'version ' || version, 'settings', null, null, null, reason from shop_settings
union all
select counted_at, counted_by, 'count', null, kind, order_id, null, null, reason from counts
union all
select struck_at, struck_by, 'count struck out', null, kind, order_id, null, null, struck_reason from counts where struck_at is not null
union all
select struck_at, struck_by, 'handover struck out', null, direction, order_id, null, null, struck_reason from handovers where struck_at is not null
union all
select "timestamp", updated_by, 'status', null, coalesce(part || ': ', '') || status, order_id, null, null, description from order_tracking
union all
select struck_at, struck_by, 'payment struck out', null, method, order_id, amount::text, null, struck_reason from payments where struck_at is not null
union all
select requested_at, requested_by, 'refund', null, kind, order_id, null, amount::text, reason from refunds
union all
select given_at, given_by, 'credit', null, 'given', from_order_id, null, amount::text, reason from credits
union all
select paid_at, paid_by, 'expense', null, kind, null, null, amount::text, description from expenses
union all
select struck_at, struck_by, 'expense struck out', null, kind, null, amount::text, null, struck_reason from expenses where struck_at is not null
union all
select made_at, made_by, 'transfer', null, from_place || ' to ' || to_place, null, null, amount::text, reason from money_transfers
union all
select verified_at, verified_by, 'payment checked', null, case when bkash_found then 'number found' when bkash_found is false then 'number not found' else 'marked cash is right' end, order_id, null, amount::text, coalesce(payment_reference, to_check)
from payments where verified_at is not null
union all
select settled_at, settled_by, 'phone entry settled', null, action, order_id, null, null, settled_note from client_actions where settled_at is not null
union all
select counted_at, counted_by, 'envelope counted', business_day::text, 'counted', null, expected_amount::text, counted_amount::text, explanation from cash_envelopes where counted_at is not null
union all
select books_closed_at, books_closed_by, 'day closed', day::text, 'closed', null, null, null, closing_note from shop_days where books_closed_at is not null
union all
select resolved_at, resolved_by, 'claim', null, solution, order_id, limit_amount::text, decided_amount::text, resolution_notes from order_issues where resolved_at is not null
union all
select withdrawn_at, withdrawn_by, 'claim withdrawn', null, solution, order_id, decided_amount::text, null, withdrawn_reason from order_issues where withdrawn_at is not null
union all
select decided_at, decided_by, 'cut from pay', (select u.full_name from users u where u.id = worker_id), decision, null, loss_amount::text, cut_amount::text, decision_text from pay_cuts where decided_at is not null;

-- Removes name, phone number and address everywhere. The one place that knows all personal columns.
create function forget_customer(customer uuid) returns void language plpgsql security definer set search_path = app, pg_temp as $$
begin
  perform 1 from users where id = customer and role = 'customer' and deleted_at is null for update;
  if not found then perform refuse('not_a_customer', 'No such customer'); end if;
  if exists (select 1 from orders where customer_id = customer and status not in ('closed', 'cancelled')) then
    perform refuse('customer_has_open_order', 'An order is still open');
  end if;
  if exists (select 1 from orders o join order_money m on m.order_id = o.id where o.customer_id = customer and m.due <> 0) then
    perform refuse('customer_has_open_money', 'Money is still due');
  end if;
  update stops s set contact_name = '-', contact_phone = null, address_line1 = '-', address_line2 = null, postal_code = null, latitude = null, longitude = null,
    finished_latitude = null, finished_longitude = null, people = '{}', received_by_name = case when received_by_name is not null then '-' end
    from orders o where o.id = s.order_id and o.customer_id = customer;
  update counts c set agreed_name = '-' from orders o where o.id = c.order_id and o.customer_id = customer and c.agreed_name is not null;
  update payments p set paid_by_name = '-', payer_phone = null from orders o where o.id = p.order_id and o.customer_id = customer;
  update refunds r set signed_by_name = '-' from orders o where o.id = r.order_id and o.customer_id = customer and r.signed_by_name is not null;
  update order_items i set notes = null from orders o where o.id = i.order_id and o.customer_id = customer and i.notes is not null;
  update orders set special_instructions = null where customer_id = customer;
  update order_reviews set comment = null where customer_id = customer;
  update client_actions a set input = '{}' from orders o where o.id = a.order_id and o.customer_id = customer and a.input is not null;
  update credits set struck_at = now(), struck_by = customer, struck_reason = 'The account was deleted' where customer_id = customer and used_on_order_id is null and struck_at is null;
  delete from addresses where user_id = customer;
  delete from user_sessions where user_id = customer;
  delete from auth_codes c using users u where u.id = customer and (c.user_id = u.id or c.sent_to in (u.phone, u.email));
  delete from notifications where user_id = customer;
  delete from message_outbox where user_id = customer;
  update users set full_name = '-', phone = null, email = null, password_hash = null, profile_picture_url = null,
    phone_verified = false, email_verified = false, is_active = false, deleted_at = now() where id = customer;
end $$;

-- The program itself may not delete addresses or empty a payment. It may only call this, and it does everything or nothing.
revoke all on function forget_customer(uuid) from public;
grant execute on function forget_customer(uuid) to ironman_app;
