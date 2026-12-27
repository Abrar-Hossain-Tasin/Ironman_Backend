-- V23__same_day_and_free_delivery.sql: the client's wishes of 2026-12-27. Clothes that come back on the day of the pickup for a higher price,
-- pickup and return without a charge, a top of the landing page that can be switched off, the shop's own designs as pictures,
-- and messages that lead to what they are about.

set search_path to app;

-- ── The numbers of the shop ──────────────────────────────────────────────────

alter table shop_settings
  add column delivery_charge_on boolean not null default true,           -- off: pickup and return cost nothing. The two numbers stay for later
  add column same_day_on        boolean not null default false,          -- whether clothes can come back on the day of the pickup
  add column same_day_type      text not null default 'percent' check (same_day_type in ('percent', 'fixed')),
  add column same_day_value     numeric(10,2) not null default 50 check (same_day_value >= 0),   -- percent of the work, or taka for an order
  add column same_day_pieces    integer not null default 50 check (same_day_pieces >= 0);        -- so many pieces a day, set by the shift lead

-- The shop collects and brings back for free. The owner can switch the charge on
insert into shop_settings (version, delivery_charge, free_delivery_from, extra_trip_charge, credit_limit, credit_days, loss_factor, claim_hours,
  change_amount, default_piece_limit, weekly_day_off, bkash_number, bkash_kind, shop_phone, shop_email, pay_cuts_allowed, delivery_charge_on, reason)
select version + 1, delivery_charge, free_delivery_from, extra_trip_charge, credit_limit, credit_days, loss_factor, claim_hours,
  change_amount, default_piece_limit, weekly_day_off, bkash_number, bkash_kind, shop_phone, shop_email, pay_cuts_allowed, false, 'Pickup and return are free'
from shop_settings order by version desc limit 1;

-- So many hours lie between the end of the pickup window and the start of the return window. Empty: this service is never done on the same day.
-- The first numbers are examples until the shift lead has set the real ones.
alter table service_categories add column same_day_hours integer check (same_day_hours between 1 and 8);
update service_categories set same_day_hours = case code when 'iron' then 2 when 'steam' then 2 when 'wash' then 4 when 'wash_iron' then 4 end;

-- ── Orders that come back on the same day ────────────────────────────────────

alter table orders
  add column same_day        boolean not null default false,
  add column same_day_charge numeric(10,2) not null default 0 check (same_day_charge >= 0),
  -- 'stays': it came back in time, or the customer wanted it later. 'off': it came later because of the shop, and costs nothing extra
  add column same_day_result text check (same_day_result in ('stays', 'off')),
  drop constraint total_adds_up,
  add constraint total_adds_up check (total_amount = services_total + delivery_charge + extra_trip_charge + same_day_charge - discount_amount - credit_amount),
  add constraint same_day_costs_more check (same_day_charge = 0 or (same_day and same_day_result is distinct from 'off')),
  add constraint only_same_day_has_a_result check (same_day or same_day_result is null);

-- The day has room for its same-day pieces. Counted like the pieces of the whole day in check_day_has_room, with the same row as lock.
-- Whoever wants the clothes later after all takes no room of a same-day piece any more.
create function check_same_day_has_room() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare most integer; booked integer;
begin
  if not new.same_day or new.picked_up_at is not null or new.status = 'cancelled'
    or (tg_op = 'UPDATE' and old.same_day and new.promised_day = old.promised_day) then return null; end if;
  perform 1 from shop_days where day = new.promised_day for no key update;
  select same_day_pieces into most from shop_settings order by version desc limit 1;
  select coalesce(sum(i.quantity), 0) into booked from orders o join order_items i on i.order_id = o.id
  where o.same_day and o.same_day_result is null and o.promised_day = new.promised_day and o.status <> 'cancelled';
  if booked > most then
    perform refuse('same_day_is_full', format('%s same-day pieces on %s, but only %s fit', booked, new.promised_day, most));
  end if;
  return null;
end $$;
create constraint trigger same_day_has_room after insert or update of promised_day, same_day on orders
  deferrable initially deferred for each row execute function check_same_day_has_room();

-- An order that comes back on the same day is never ready four hours before. It is on the list of problems from one hour before its window on.
create function late_since(kind text, order_status text, day date, starts_at time, ends_at time, same_day boolean) returns timestamptz language sql immutable
  return case when same_day and kind = 'delivery' and order_status not in ('ready', 'delivery_planned', 'out_for_delivery', 'delivered', 'closed', 'cancelled')
    then (day + starts_at - interval '1 hour') at time zone 'Asia/Dhaka' else late_since(kind, order_status, day, starts_at, ends_at) end;

-- The view of V7. Only the call of late_since is new.
create or replace view order_problems as
select 'late' as kind, o.id as order_id, null::uuid as piece_id,
  coalesce(case when s.kind = 'pickup' or o.status in ('delivery_planned', 'out_for_delivery') then s.delivery_man_id end,
    (select updated_by from order_tracking where order_id = o.id and updated_by is not null order by "timestamp" desc limit 1)) as person_id, l.since
from stops s join orders o on o.id = s.order_id join time_windows w on w.id = s.window_id
cross join lateral (select late_since(s.kind, o.status, s.day, w.starts_at, w.ends_at, o.same_day) as since) l
where s.state in ('open', 'planned', 'on_the_way', 'arrived') and l.since < now()
union all
select s.state, s.order_id, null, s.delivery_man_id, s.finished_at from stops s join orders o on o.id = s.order_id
where s.state in ('nobody_home', 'not_paid') and o.status not in ('delivered', 'closed', 'cancelled')
  and not exists (select 1 from stops n where n.order_id = s.order_id and n.kind = s.kind and n.trip_number > s.trip_number)
union all
select 'counts_differ', shop.order_id, null, shop.counted_by, shop.counted_at
from orders o join counts shop on shop.order_id = o.id and shop.kind = 'shop' and shop.struck_at is null join counts door on door.order_id = o.id and door.kind = 'door' and door.struck_at is null
where o.status not in ('closed', 'cancelled')
  and not exists (select 1 from counts c where c.order_id = o.id and c.kind = 'office' and c.struck_at is null and c.counted_at > shop.counted_at)
  and exists (select 1 from (select * from count_lines where count_id = shop.id) a full join (select * from count_lines where count_id = door.id) b using (order_item_id)
              where coalesce(a.quantity, 0) <> coalesce(b.quantity, 0))
union all
select 'missing_piece', p.order_id, p.id, p.last_person_id, p.missing_since from pieces p where p.mark = 'missing'
union all
select 'waiting_for_cancel_yes', id, null, stopped_by, stopped_at from orders where stopped_at is not null and stop_agreed_at is null
union all
select 'customer_to_call', order_id, null, user_id, created_at from message_outbox where channel = 'call' and state = 'waiting'
union all
select 'money_to_give_back', o.id, null, o.customer_id, o.updated_at from orders o join order_money m on m.order_id = o.id where m.due < 0 and o.status <> 'closed'
union all   -- handed over, but not paid: less cash, or a bKash number that was not found. The office calls
select 'delivered_not_paid', o.id, null, o.customer_id, o.delivered_at from orders o join order_money m on m.order_id = o.id
where o.status = 'delivered' and m.due_now > 0 and o.pay_later_allowed is not true
union all   -- waits for the owner
select 'asks_pay_later', id, null, pay_later_asked_by, pay_later_asked_at from orders where pay_later_asked_at is not null and pay_later_allowed is null and status not in ('closed', 'cancelled')
union all
select 'message_not_sent', order_id, null, user_id, created_at from message_outbox where state = 'failed'
union all   -- a tap that did not fit any more, or a phone that showed another total
select to_check, order_id, null, user_id, done_at from client_actions where to_check is not null and settled_at is null
union all
select 'cash_to_check', order_id, null, cash_holder_id, collected_at from payments where to_check is not null and verified_at is null and struck_at is null;

-- The view of V22. Only the call of late_since in the last part is new.
create or replace view problems as
select * from order_problems
union all
select 'stain_without_answer', p.order_id, q.piece_id, q.asked_by, q.asked_at from piece_questions q join pieces p on p.id = q.piece_id where q.answer is null
union all
select 'claim', order_id, piece_id, coalesce(proposed_by, reported_by), created_at from order_issues where status in ('open', 'in_review')
union all   -- decided, but not paid yet
select 'compensation_to_pay', i.order_id, i.piece_id, o.customer_id, i.resolved_at from order_issues i join orders o on o.id = i.order_id
where i.status = 'resolved' and i.solution = 'money' and i.withdrawn_at is null
  and i.decided_amount > coalesce((select sum(amount) from refunds where issue_id = i.id and status = 'processed'), 0)
union all
select 'cash_difference', null, null, delivery_man_id, coalesce(counted_at, closed_at) from cash_envelopes
where coalesce(counted_amount, amount) <> expected_amount and explanation is null
union all   -- waits for the owner
select 'cut_to_decide', p.order_id, c.piece_id, c.worker_id, c.answered_at from pay_cuts c left join pieces p on p.id = c.piece_id where c.answered_at is not null and c.decision is null
union all   -- somebody has to call the customer
select 'found_not_told', p.order_id, f.piece_id, o.customer_id, f.since from findings_to_tell f join pieces p on p.id = f.piece_id join orders o on o.id = p.order_id
union all   -- it is for today, and no delivery man has it
select 'nobody_has_it', s.order_id, null, null, greatest(s.updated_at, s.day::timestamp at time zone 'Asia/Dhaka')
from stops s join orders o on o.id = s.order_id join time_windows w on w.id = s.window_id
where s.state = 'open' and s.day = (now() at time zone 'Asia/Dhaka')::date and late_since(s.kind, o.status, s.day, w.starts_at, w.ends_at, o.same_day) >= now();

-- ── The landing page ─────────────────────────────────────────────────────────

alter table landing_page add column hero_shown boolean not null default true;   -- off: the page begins with what comes after its top

-- In points, so that a page keeps the place free until the picture is there. Empty: from before this file
alter table landing_pictures
  add column width  integer check (width > 0),
  add column height integer check (height > 0);

-- The shop's own design: the picture alone is the slide or the announcement. It is shown whole, and it needs no words
alter table hero_slides
  add column whole_picture boolean not null default false,
  alter column title_bn drop not null,
  add constraint slide_has_words check (title_bn is not null or whole_picture),
  add constraint whole_slide_has_a_picture check (picture_id is not null or not whole_picture);
alter table announcements
  add column whole_picture boolean not null default false,
  add column on_page       boolean not null default false,                      -- also as a banner on the page itself, for as long as it runs
  alter column title_bn drop not null,
  add constraint announcement_has_words check (title_bn is not null or whole_picture),
  add constraint whole_announcement_has_a_picture check (picture_id is not null or not whole_picture);

-- ── Messages ─────────────────────────────────────────────────────────────────

-- What the message is about, the word of message_outbox.kind. A tap on it opens the right page. Empty: from before this file
alter table notifications add column kind text;

-- The same message at the bell, so that a tap on the phone marks it as read there. Empty: from before this file
alter table message_outbox add column notification_id uuid references notifications(id) on delete set null;
create index message_outbox_notification on message_outbox(notification_id);
