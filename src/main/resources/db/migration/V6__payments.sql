-- V6__payments.sql: money from and to the customer, what is still due, and the rule that an order adds up. Step 1.5

-- There is only test data before the opening, so today's form goes, with every test row that hangs on it, and the final form is made new.
set search_path to app;
truncate table payments, refunds, payment_webhook_events, payment_audit_events cascade;
drop table payments cascade;
drop table refunds cascade;
drop table payment_webhook_events cascade;
drop table payment_audit_events cascade;

-- One row: a payment. A wrong entry is not deleted: it is struck out with name, time and reason, and the right one is added.
create table payments (
  id                 uuid primary key default gen_random_uuid(),
  order_id           uuid not null references orders(id),
  stop_id            uuid,                                       -- the visit; empty: paid earlier or in the shop
  method             text not null check (method in ('cash', 'bkash')),
  amount             numeric(10,2) not null check (amount > 0),
  paid_by_name       text not null,                              -- who handed over the money
  collected_by       uuid not null references users(id),         -- who took the cash or typed the bKash number
  cash_holder_id     uuid references users(id),                  -- the delivery man who carries it; empty: straight into the shop
  payment_reference  text,                                       -- bKash transaction number
  payer_phone        text,
  bkash_found        boolean,                                    -- empty: nobody has checked yet
  to_check           text,                                       -- cash that came with a step that did not fit: why the office must look at it
  verified_by        uuid references users(id),                  -- who looked up the number, or settled the mark
  verified_at        timestamptz,
  collected_at       timestamptz not null,
  business_day       date not null default shop_day() references shop_days(day),
  saved_at           timestamptz not null default now(),
  notes              text,
  struck_at          timestamptz,
  struck_by          uuid references users(id),
  struck_reason      text,
  struck_day         date references shop_days(day),
  envelope_id        uuid,                                       -- the envelope it went into (table in V10)
  foreign key (stop_id, order_id) references stops(id, order_id),
  constraint bkash_has_a_number check ((method = 'bkash') = (payment_reference is not null)),
  constraint bkash_number_form check (payment_reference ~ '^[A-Za-z0-9]{6,20}$'),
  constraint only_bkash_is_looked_up check (method = 'bkash' or bkash_found is null),
  constraint only_cash_is_marked check (method = 'cash' or to_check is null),
  constraint cash_has_a_holder check (method = 'cash' or cash_holder_id is null),
  constraint checked_has_a_name check (num_nonnulls(verified_by, verified_at) in (0, 2)
    and case method when 'bkash' then (bkash_found is null) = (verified_at is null) else verified_at is null or to_check is not null end),
  constraint struck_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason, struck_day) in (0, 4))
);
-- One number counts for one order. A number that was not found, or was struck out, can be used where it belongs.
create unique index bkash_number_once on payments(upper(payment_reference)) where bkash_found is not false and struck_at is null;
create index payments_order on payments(order_id);
create index payments_holder on payments(cash_holder_id, business_day);
create index payments_day on payments(business_day);
create index payments_to_check on payments(collected_at) where method = 'bkash' and bkash_found is null and struck_at is null;
create index payments_marked on payments(saved_at) where to_check is not null and verified_at is null and struck_at is null;
create index payments_envelope on payments(envelope_id) where envelope_id is not null;
call keep_history('payments', 'once:bkash_found', 'once:verified_by', 'once:verified_at', 'once:envelope_id',
  'once:struck_at', 'once:struck_by', 'once:struck_reason', 'once:struck_day', 'clear:paid_by_name', 'clear:payer_phone');

-- One row: money back to a customer.
create table refunds (
  id                     uuid primary key default gen_random_uuid(),
  order_id               uuid not null references orders(id),
  kind                   text not null check (kind in ('bill', 'compensation')),   -- too much paid, or a claim
  issue_id               uuid,
  amount                 numeric(10,2) not null check (amount > 0),
  reason                 text not null check (btrim(reason) <> ''),
  method                 text not null check (method in ('bkash', 'cash')),
  status                 text not null default 'pending' check (status in ('pending', 'processed', 'failed')),
  transaction_reference  text,
  signed_by_name         text,                                   -- who signed for cash
  requested_by           uuid not null references users(id),
  requested_at           timestamptz not null default now(),
  processed_by           uuid references users(id),
  processed_at           timestamptz,
  business_day           date references shop_days(day),         -- the day it was paid
  constraint compensation_has_a_claim check ((kind = 'compensation') = (issue_id is not null)),
  constraint processed_has_a_name check ((status = 'pending') = (processed_by is null) and (status = 'pending') = (processed_at is null)),
  constraint refund_has_a_proof check (status <> 'processed' or (business_day is not null
    and case method when 'bkash' then transaction_reference is not null else signed_by_name is not null end))
);
create index refunds_order on refunds(order_id);
create index refunds_open on refunds(requested_at) where status = 'pending';
call keep_rows('refunds', 'id', 'order_id', 'kind', 'issue_id', 'amount', 'reason', 'requested_by', 'requested_at');

-- One row: a credit for the customer's next order. Never paid out.
create table credits (
  id                uuid primary key default gen_random_uuid(),
  customer_id       uuid not null references users(id),
  amount            numeric(10,2) not null check (amount > 0),
  reason            text not null check (btrim(reason) <> ''),
  given_by          uuid not null references users(id),
  given_at          timestamptz not null default now(),
  expires_on        date not null,                               -- 90 days
  from_order_id     uuid references orders(id),
  used_on_order_id  uuid references orders(id),                  -- empty again if that order is cancelled before pickup
  used_amount       numeric(10,2),
  struck_at         timestamptz,
  struck_by         uuid references users(id),
  struck_reason     text,
  version           integer not null default 0,                 -- two bookings at once cannot use it twice
  constraint credit_used_once check ((used_on_order_id is null) = (used_amount is null)),
  constraint credit_not_more_than_given check (used_amount > 0 and used_amount <= amount),
  constraint struck_credit_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason) in (0, 3)),
  constraint struck_credit_is_not_used check (struck_at is null or used_on_order_id is null)
);
create index credits_customer on credits(customer_id) where used_on_order_id is null and struck_at is null;
create index credits_order on credits(used_on_order_id) where used_on_order_id is not null;
call keep_rows('credits', 'id', 'customer_id', 'amount', 'reason', 'given_by', 'given_at', 'expires_on');

-- A paid or failed refund is finished.
create function check_refund() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare paid numeric; back numeric;
begin
  if tg_op = 'UPDATE' and old.status <> 'pending' and (to_jsonb(old) - 'signed_by_name') is distinct from (to_jsonb(new) - 'signed_by_name') then
    perform refuse('history_stays', 'A finished refund cannot be changed');
  end if;
  if new.kind = 'bill' and new.status <> 'failed' then
    perform 1 from orders where id = new.order_id for no key update;
    select coalesce(sum(amount), 0) into paid from payments where order_id = new.order_id and struck_at is null and bkash_found is not false;
    select coalesce(sum(amount), 0) into back from refunds where order_id = new.order_id and kind = 'bill' and status <> 'failed' and id <> new.id;
    if back + new.amount > paid then
      perform refuse('refund_not_more_than_paid', format('Paid %s, already going back %s, asked %s', paid, back, new.amount));
    end if;
  end if;
  return new;
end $$;
create trigger check_refund before insert or update on refunds for each row execute function check_refund();

-- What an order costs, what was paid, what is still due. Not stored, so it cannot disagree with the payments.
-- due_now: what the delivery man takes. A piece that is not in a parcel is not asked for yet.
create view order_money as
select o.id as order_id, b.bill, coalesce(p.paid, 0) as paid, coalesce(p.not_checked, 0) as not_checked, coalesce(r.refunded, 0) as refunded,
  b.bill - coalesce(p.paid, 0) + coalesce(r.refunded, 0) as due,
  b.bill - coalesce(l.later, 0) - coalesce(p.paid, 0) + coalesce(r.refunded, 0) as due_now
from orders o
cross join lateral (select case when o.status = 'cancelled' then 0 else o.total_amount end as bill) b
left join lateral (select sum(amount) as paid, sum(amount) filter (where method = 'bkash' and bkash_found is null) as not_checked
  from payments where order_id = o.id and struck_at is null and bkash_found is not false) p on true
left join lateral (select sum(amount) as refunded from refunds where order_id = o.id and kind = 'bill' and status = 'processed') r on true
left join lateral (select sum(price) as later from pieces where order_id = o.id and delivery_stop_id is null) l on true;

-- Money of a closed day stays as it is. A later correction gets today's date.
create function check_books_open() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare col text; d date; closed timestamptz;
begin
  foreach col in array tg_argv loop
    d := (to_jsonb(new) ->> col)::date;
    if d is null or (tg_op = 'UPDATE' and to_jsonb(old) ->> col = d::text) then continue; end if;
    perform open_day(d);
    select books_closed_at into closed from shop_days where day = d for share;
    if closed is not null then perform refuse('day_is_closed', format('The money of %s is closed', d)); end if;
  end loop;
  return new;
end $$;
create trigger check_books_open before insert or update on payments for each row execute function check_books_open('business_day', 'struck_day');
create trigger check_books_open before insert or update on refunds for each row execute function check_books_open('business_day');

-- A parcel is handed over only for the full amount, or if the owner allowed "pay later".
-- What has already happened is always saved: with a reason in less_paid_reason it passes, and the order is on the list of problems until it is paid.
create function check_parcel_paid() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare rest numeric;
begin
  if new.less_paid_reason is not null or exists (select 1 from orders where id = new.order_id and pay_later_allowed) then return null; end if;
  select due_now into rest from order_money where order_id = new.order_id;
  if rest > 0 then perform refuse('parcel_needs_money', format('%s taka are still due', rest)); end if;
  return null;
end $$;
create constraint trigger parcel_paid after update of state on stops deferrable initially deferred
  for each row when (new.kind = 'delivery' and new.state = 'done' and old.state <> 'done') execute function check_parcel_paid();

-- At the end of every change of an order: the pieces are the ones that were counted, the bill is their sum,
-- the status is the part furthest behind, and "ready" means that every piece is there.
create function check_order() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare
  o orders; wanted numeric; behind integer; wrong_credit boolean;
  steps constant text[] := array['waiting', 'sorted', 'cleaning', 'ironing', 'final_check', 'ready'];
begin
  select * into o from orders where id = (to_jsonb(new) ->> tg_argv[0])::uuid for no key update;
  if o.status = 'cancelled' then
    if exists (select 1 from stops where order_id = o.id and state in ('open', 'planned', 'on_the_way', 'arrived')) or exists (select 1 from credits where used_on_order_id = o.id) then
      perform refuse('cancelled_lets_go', format('Order %s is cancelled, but still has a visit or a credit', o.order_number));
    end if;
    return null;
  end if;

  if o.picked_up_at is null then
    if exists (select 1 from pieces where order_id = o.id and mark is distinct from 'typed_by_mistake') then
      perform refuse('pieces_are_the_count', format('Order %s was not picked up, but has pieces', o.order_number));
    end if;
    select sum(quantity * unit_price) into wanted from order_items where order_id = o.id;
  else
    -- one row for each piece that both sides counted at the door, not more and not less
    if not exists (select 1 from counts where order_id = o.id and kind = 'door' and struck_at is null) then
      perform refuse('picked_up_needs_a_count', format('Order %s was not counted at the door', o.order_number));
    end if;
    if exists (select 1 from order_items i where i.order_id = o.id and (select count(*) from pieces p where p.order_item_id = i.id and not p.is_extra and p.mark is distinct from 'typed_by_mistake') <>
        coalesce((select l.quantity from count_lines l join counts c on c.id = l.count_id where c.order_id = o.id and c.kind = 'door' and c.struck_at is null and l.order_item_id = i.id), 0)) then
      perform refuse('pieces_are_the_count', format('Order %s: the pieces are not the ones that were counted at the door', o.order_number));
    end if;
    select sum(price) into wanted from pieces where order_id = o.id;
  end if;
  if o.services_total <> coalesce(wanted, 0) then
    perform refuse('bill_is_the_sum', format('Order %s says %s, its pieces cost %s', o.order_number, o.services_total, coalesce(wanted, 0)));
  end if;
  if exists (select 1 from pieces p join order_items i on i.id = p.order_item_id where p.order_id = o.id and p.price > i.unit_price) then
    perform refuse('piece_not_above_its_price', format('Order %s has a piece above the booked price', o.order_number));
  end if;
  select coalesce(sum(charge), 0) into wanted from stops where order_id = o.id and state <> 'cancelled';
  if o.extra_trip_charge <> wanted then
    perform refuse('extra_trips_add_up', format('Order %s says %s for extra trips, its stops cost %s', o.order_number, o.extra_trip_charge, wanted));
  end if;
  select coalesce(sum(used_amount), 0), coalesce(bool_or(customer_id <> o.customer_id or expires_on < shop_day(o.created_at)), false)
    into wanted, wrong_credit from credits where used_on_order_id = o.id;
  if wrong_credit then
    perform refuse('credit_is_valid', format('Order %s uses a credit of somebody else, or an old one', o.order_number));
  end if;
  if o.credit_amount <> wanted then
    perform refuse('credits_add_up', format('Order %s says %s from credits, the credits say %s', o.order_number, o.credit_amount, wanted));
  end if;

  select min(array_position(steps, step)) into behind from order_parts where order_id = o.id;
  if behind is null
     or (o.status in ('booked', 'pickup_planned', 'on_the_way_to_pickup', 'picked_up') and behind > 1)
     or (o.status = any (array['in_shop'] || steps[2:6]) and o.status <> (array['in_shop'] || steps[2:6])[behind])
     or (o.status in ('delivery_planned', 'out_for_delivery', 'delivered', 'closed') and behind < 6) then
    perform refuse('status_follows_parts', format('Order %s is "%s", but its slowest part is "%s"', o.order_number, o.status, steps[behind]));
  end if;

  -- ready: no piece is left over. Each one is packed, missing, or comes later with the customer's yes.
  select count(*) into behind from order_parts op join order_items i on i.part_id = op.id join pieces p on p.order_item_id = i.id
  where op.order_id = o.id and op.step = 'ready' and p.accepted_at is null and p.later_agreed_at is null
    and coalesce(p.mark, '') not in ('missing', 'lost', 'not_handed_over');
  if behind > 0 then
    perform refuse('ready_needs_all_pieces', format('Order %s: %s pieces are not accepted yet', o.order_number, behind));
  end if;
  return null;
end $$;
create constraint trigger order_adds_up after insert or update on orders deferrable initially deferred for each row execute function check_order('id');
create constraint trigger order_adds_up after insert on order_items deferrable initially deferred for each row execute function check_order('order_id');
create constraint trigger order_adds_up after insert or update of step on order_parts deferrable initially deferred for each row execute function check_order('order_id');
create constraint trigger order_adds_up after insert or update of price, mark, accepted_at, later_agreed_at on pieces deferrable initially deferred for each row execute function check_order('order_id');
create constraint trigger order_adds_up after update of struck_at on counts deferrable initially deferred for each row when (new.kind = 'door') execute function check_order('order_id');
create constraint trigger order_adds_up after insert or update of charge, state on stops deferrable initially deferred for each row execute function check_order('order_id');
create constraint trigger order_adds_up after update of used_on_order_id, used_amount on credits deferrable initially deferred for each row
  when (new.used_on_order_id is not null) execute function check_order('used_on_order_id');

-- An order closes 48 hours after delivery, when nothing is due, no number is unchecked, no claim is open and no piece is left.
create function check_closing() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare m order_money;
begin
  select * into m from order_money where order_id = new.id;
  if m.due <> 0 or m.not_checked > 0 then
    perform refuse('closed_needs_checked_money', format('Due %s, not checked %s', m.due, m.not_checked));
  elsif exists (select 1 from order_issues where order_id = new.id and status in ('open', 'in_review')) then
    perform refuse('closed_needs_answers', 'A claim is still open');
  elsif exists (select 1 from piece_places where order_id = new.id and place not in ('with_customer', 'lost', 'not_handed_over')) then
    perform refuse('closed_needs_all_pieces', 'A piece is still in the shop, on the way or missing');
  elsif new.delivered_at + make_interval(hours => (select claim_hours from shop_settings where version = new.settings_version)) > now() then
    perform refuse('closed_after_48_hours', 'The customer can still report something');
  end if;
  return null;
end $$;
create constraint trigger order_closing after update of status on orders deferrable initially deferred
  for each row when (new.status = 'closed' and old.status <> 'closed') execute function check_closing();

-- One row: a message from a payment company. Today only in the code and switched off. Kept as it is for automatic bKash later.
create table payment_webhook_events (
  id                uuid primary key default gen_random_uuid(),
  provider          varchar(32) not null,
  event_id          varchar(160),
  idempotency_key   varchar(200) not null unique,
  payload_sha256    varchar(64) not null,
  signature_header  text,
  request_headers   text,
  raw_payload       text not null,
  status            varchar(32) not null,
  payment_id        uuid references payments(id),
  order_id          uuid references orders(id),
  attempt_count     integer not null default 0,
  last_error        text,
  next_retry_at     timestamptz,
  processed_at      timestamptz,
  created_at        timestamptz not null default now(),
  updated_at        timestamptz not null default now()
);
