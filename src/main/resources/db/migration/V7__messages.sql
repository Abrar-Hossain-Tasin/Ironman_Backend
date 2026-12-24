-- V7__messages.sql: messages that wait to be sent, the call list, and what went wrong. Step 1.6

set search_path to app;

-- One row: one message on one way out. It is saved together with the change it tells about, and sent afterwards.
-- The sender takes it with "for update skip locked", sets next_try_at two minutes ahead, commits, and only then sends it.
-- Codes for signing in never stand here, because the text would show them.
create table message_outbox (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null references users(id),
  order_id       uuid references orders(id),
  kind           text not null,                                 -- for example 'count', 'on_the_way', 'late', 'question'
  channel        text not null check (channel in ('push', 'sms', 'email', 'call')),   -- 'call': the office's call list
  send_to        text,                                          -- phone number or e-mail; empty for push
  title          text,                                          -- subject of an e-mail, first line in the app; empty for an SMS
  body           text not null,
  dedupe_key     text not null constraint message_once unique,  -- for example 'count:<count id>:sms'
  state          text not null default 'waiting' check (state in ('waiting', 'done', 'failed', 'dropped')),   -- 'failed': on the list of problems
  attempts       integer not null default 0,
  next_try_at    timestamptz not null default now(),            -- after a failure: 1, 5, 30 minutes, 2 hours
  drop_after     timestamptz,                                   -- "he is near" is worth nothing after 15 minutes
  last_error     text,
  only_test      boolean not null default false,                -- a test sender took it, so nobody got it
  done_at        timestamptz,
  done_by        uuid references users(id),                     -- who made the call, or took care of a message that failed
  created_at     timestamptz not null default now(),
  check ((state = 'done') = (done_at is not null)),
  check (channel = 'push' or state <> 'waiting' or send_to is not null)
);
create index message_outbox_open on message_outbox(next_try_at) where state in ('waiting', 'failed');
create index message_outbox_order on message_outbox(order_id);
grant delete on message_outbox to ironman_app;

-- From when on a visit is late. A delivery is on the list four hours before its window if the order is not ready by then.
create function late_since(kind text, order_status text, day date, starts_at time, ends_at time) returns timestamptz language sql immutable
  return (case when kind = 'delivery' and order_status in ('booked', 'pickup_planned', 'on_the_way_to_pickup', 'picked_up', 'in_shop', 'sorted', 'cleaning', 'ironing', 'final_check')
    then day + starts_at - interval '4 hours' else day + ends_at end) at time zone 'Asia/Dhaka';

-- What went wrong with an order, a visit, a phone or a message, with a name beside it: the delivery man of a late visit, otherwise who touched the order last.
create view order_problems as
select 'late' as kind, o.id as order_id, null::uuid as piece_id,
  coalesce(case when s.kind = 'pickup' or o.status in ('delivery_planned', 'out_for_delivery') then s.delivery_man_id end,
    (select updated_by from order_tracking where order_id = o.id and updated_by is not null order by "timestamp" desc limit 1)) as person_id, l.since
from stops s join orders o on o.id = s.order_id join time_windows w on w.id = s.window_id
cross join lateral (select late_since(s.kind, o.status, s.day, w.starts_at, w.ends_at) as since) l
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
