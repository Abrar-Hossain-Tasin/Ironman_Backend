-- V10__cash_and_closing.sql: expenses, envelopes, refunds that went wrong, closing a day, where every taka is. Part 4

set search_path to app;

-- One row: money that went out: soap, petrol, wages, overtime. A shortage that the shop accepts is one too.
create table expenses (
  id               uuid primary key default gen_random_uuid(),
  kind             text not null check (kind in ('supplies', 'petrol_and_calls', 'wage', 'overtime', 'repair', 'shortage', 'other')),
  description      text not null check (btrim(description) <> ''),
  amount           numeric(10,2) not null check (amount > 0),
  paid_from        text not null check (paid_from in ('shop_cash', 'bkash', 'owner', 'delivery_man')),
  cash_holder_id   uuid references users(id),                    -- only for a shortage: on whose name it stood
  taken_by_name    text not null check (btrim(taken_by_name) <> ''),
  taken_by_id      uuid references users(id),                    -- if it was one of the staff
  period_from      date,                                         -- for wages
  period_to        date,
  paid_by          uuid not null references users(id),
  paid_at          timestamptz not null default now(),
  business_day     date not null default shop_day() references shop_days(day),
  struck_at        timestamptz,
  struck_by        uuid references users(id),
  struck_reason    text,
  struck_day       date references shop_days(day),
  constraint only_a_shortage_leaves_a_man check ((kind = 'shortage') = (paid_from = 'delivery_man') and (kind = 'shortage') = (cash_holder_id is not null)),
  constraint wage_has_a_period check (kind <> 'wage' or (num_nonnulls(taken_by_id, period_from, period_to) = 3 and period_from <= period_to)),
  constraint struck_expense_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason, struck_day) in (0, 4))
);
create index expenses_day on expenses(business_day);
create index expenses_person on expenses(taken_by_id, period_from) where taken_by_id is not null;

-- One row: money moved inside the shop's own places: change for a delivery man, money to the bank or the owner.
-- A mistake is moved back with a new row.
create table money_transfers (
  id            uuid primary key default gen_random_uuid(),
  from_place    text not null,
  to_place      text not null,
  person_id     uuid references users(id),                       -- the delivery man
  amount        numeric(10,2) not null check (amount > 0),
  reason        text not null check (btrim(reason) <> ''),
  made_by       uuid not null references users(id),
  made_at       timestamptz not null default now(),
  business_day  date not null default shop_day() references shop_days(day),
  constraint known_ways check ((from_place, to_place) in (('owner', 'shop_cash'), ('shop_cash', 'owner'), ('owner', 'bkash'),
    ('bkash', 'owner'), ('bkash', 'shop_cash'), ('shop_cash', 'bkash'), ('shop_cash', 'delivery_man'),
    ('owner', 'delivery_man'))),   -- the last one only for money that was too much and that nobody can explain
  constraint change_has_a_name check ((to_place = 'delivery_man') = (person_id is not null))
);
create index money_transfers_day on money_transfers(business_day);

-- One row: the envelope of one delivery man after a shift.
create table cash_envelopes (
  id                uuid primary key default gen_random_uuid(),
  delivery_man_id   uuid not null references users(id),
  business_day      date not null references shop_days(day),
  expected_amount   numeric(10,2) not null,                      -- what stood on his name, with the change and what was open from before
  carried_amount    numeric(10,2) not null default 0,            -- the part of it that was open from earlier envelopes
  amount            numeric(10,2) not null check (amount >= 0),  -- what he wrote on it
  handed_to         text not null check (handed_to in ('box', 'accounts')),
  note              text,
  closed_at         timestamptz not null,
  counted_amount    numeric(10,2) check (counted_amount >= 0),
  counted_by        uuid references users(id),
  counted_at        timestamptz,
  explanation       text,                                        -- a difference stays red until it has one
  explained_by      uuid references users(id),
  explained_at      timestamptz,
  constraint counted_has_a_name check (num_nonnulls(counted_amount, counted_by, counted_at) in (0, 3)),
  constraint somebody_else_counts check (counted_by <> delivery_man_id),
  constraint explained_has_a_name check (num_nonnulls(explanation, explained_by, explained_at) in (0, 3))
);
create index cash_envelopes_man on cash_envelopes(delivery_man_id, business_day);
create index cash_envelopes_open on cash_envelopes(business_day) where counted_at is null;
create index cash_envelopes_day on cash_envelopes(business_day);
alter table payments add foreign key (envelope_id) references cash_envelopes(id);   -- the orders behind the envelope

call keep_history('expenses', 'once:struck_at', 'once:struck_by', 'once:struck_reason', 'once:struck_day');
call keep_history('money_transfers');
call keep_history('cash_envelopes', 'once:counted_amount', 'once:counted_by', 'once:counted_at',
  'once:explanation', 'once:explained_by', 'once:explained_at');

create trigger check_books_open before insert or update on expenses for each row execute function check_books_open('business_day', 'struck_day');
create trigger check_books_open before insert on money_transfers for each row execute function check_books_open('business_day');
create trigger check_books_open before insert on cash_envelopes for each row execute function check_books_open('business_day');

-- What an envelope should hold, and what was really in it. A payment that a phone without internet reports later belongs to the
-- envelope of its evening, and a payment that is struck out does not belong to it any more.
-- Red: another amount than expected and no explanation. If only the difference from before is missing again, nothing new has happened.
create view envelope_results as
select e.id, e.delivery_man_id, e.business_day, r.expected, e.counted_amount - r.expected as difference,
  e.counted_at is not null and e.explanation is null
    and e.counted_amount not between least(r.expected, r.expected - e.carried_amount) and greatest(r.expected, r.expected - e.carried_amount) as is_red
from cash_envelopes e
cross join lateral (
  select e.expected_amount + coalesce(sum(p.amount) filter (where p.saved_at > e.closed_at), 0)
    - coalesce(sum(p.amount) filter (where p.struck_at > e.closed_at), 0) as expected
  from payments p where p.envelope_id = e.id) r;

-- A refund that was typed wrong is struck out like a payment, and the right one is added.
alter table refunds add column struck_at timestamptz, add column struck_by uuid references users(id), add column struck_reason text,
  add column struck_day date references shop_days(day),
  add constraint struck_refund_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason, struck_day) in (0, 4)
    and (struck_at is null or status = 'failed'));
create index refunds_day on refunds(business_day) where business_day is not null;
drop trigger check_books_open on refunds;
create trigger check_books_open before insert or update on refunds for each row execute function check_books_open('business_day', 'struck_day');

create or replace function check_refund() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare paid numeric; back numeric;
begin
  if tg_op = 'UPDATE' and old.status <> 'pending' and (to_jsonb(old) - 'signed_by_name') is distinct from (to_jsonb(new) - 'signed_by_name')
     and not (old.status = 'processed' and new.status = 'failed' and new.struck_at is not null
       and (to_jsonb(old) - '{status,struck_at,struck_by,struck_reason,struck_day}'::text[]) = (to_jsonb(new) - '{status,struck_at,struck_by,struck_reason,struck_day}'::text[])) then
    perform refuse('history_stays', 'A finished refund cannot be changed, only struck out');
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

-- Every way a taka went, read from the documents above. One row takes it from one place and puts it into another,
-- so nothing can appear or vanish.
create view money_moves as
select collected_at as moved_at, business_day, 'payment' as what, 'customer' as from_place, null::uuid as from_person_id,
  case when method = 'bkash' then 'bkash_not_checked' when cash_holder_id is not null then 'delivery_man' else 'shop_cash' end as to_place,
  cash_holder_id as to_person_id, amount, id as source_id, order_id
from payments
union all
select verified_at, business_day, 'bkash_check', 'bkash_not_checked', null, case when bkash_found then 'bkash' else 'customer' end, null, amount, id, order_id
from payments where bkash_found is not null
union all
select struck_at, struck_day, 'payment', case when method = 'cash' and cash_holder_id is not null then 'delivery_man' when method = 'cash' then 'shop_cash'
  when bkash_found then 'bkash' else 'bkash_not_checked' end, cash_holder_id, 'customer', null, amount, id, order_id
from payments where struck_at is not null and bkash_found is not false
union all
select closed_at, business_day, 'envelope', 'delivery_man', delivery_man_id, 'envelope', delivery_man_id, amount, id, null
from cash_envelopes where amount > 0
union all
select counted_at, business_day, 'count', 'envelope', delivery_man_id, 'shop_cash', null, counted_amount, id, null
from cash_envelopes where counted_amount > 0
union all   -- a difference between the note on the envelope and the count goes back onto the delivery man's name
select counted_at, business_day, 'difference', 'envelope', delivery_man_id, 'delivery_man', delivery_man_id, amount - counted_amount, id, null
from cash_envelopes where counted_amount <> amount
union all
select made_at, business_day, 'transfer', from_place, null, to_place, person_id, amount, id, null
from money_transfers
union all
select processed_at, business_day, 'refund', case method when 'cash' then 'shop_cash' else 'bkash' end, null, 'paid_out', null, amount, id, order_id
from refunds where status = 'processed' or struck_at is not null
union all
select struck_at, struck_day, 'refund', 'paid_out', null, case method when 'cash' then 'shop_cash' else 'bkash' end, null, amount, id, order_id
from refunds where struck_at is not null
union all
select paid_at, business_day, kind, paid_from, cash_holder_id, 'paid_out', null, amount, id, null
from expenses
union all
select struck_at, struck_day, kind, 'paid_out', null, paid_from, cash_holder_id, amount, id, null
from expenses where struck_at is not null;

-- Where every taka is that came in. (Place 1, "still due", is order_money.)
create view money_places as
select place, person_id, sum(amount) as amount from (
  select to_place as place, to_person_id as person_id, amount from money_moves
  union all
  select from_place, from_person_id, -amount from money_moves) m
where place <> 'customer'
group by place, person_id;

-- The expected amount is not typed by anybody: it is what stands on the delivery man's name.
create function check_envelope() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare wanted numeric;
begin
  select coalesce(sum(amount), 0) into wanted from money_places where place = 'delivery_man' and person_id = new.delivery_man_id;
  if new.expected_amount <> wanted then
    perform refuse('envelope_expects_his_cash', format('%s stands on his name, not %s', wanted, new.expected_amount));
  end if;
  return new;
end $$;
create trigger check_envelope before insert on cash_envelopes for each row execute function check_envelope();

-- A day closes when all its cash was in an envelope and counted, every difference is explained, and every bKash number is checked.
create function check_day_closing() returns trigger language plpgsql set search_path = app, pg_temp as $$
begin
  if old.books_closed_at is not null then
    if (old.books_closed_at, old.books_closed_by, old.closing_note) is distinct from (new.books_closed_at, new.books_closed_by, new.closing_note) then
      perform refuse('history_stays', 'A closed day stays closed');
    end if;
    return new;
  end if;
  if new.books_closed_at is null then return new; end if;
  if new.day >= shop_day() then
    perform refuse('day_is_not_over', 'Money can still come in today');
  end if;
  if exists (select 1 from payments where business_day = new.day and cash_holder_id is not null and envelope_id is null and struck_at is null)
     or exists (select 1 from money_transfers m where m.business_day = new.day and m.from_place = 'shop_cash' and m.to_place = 'delivery_man'
                and not exists (select 1 from cash_envelopes e where e.delivery_man_id = m.person_id and e.closed_at >= m.made_at)) then
    perform refuse('closing_needs_envelopes', 'A delivery man still has cash or change of this day');
  elsif exists (select 1 from cash_envelopes where business_day = new.day and counted_at is null) then
    perform refuse('closing_needs_counts', 'An envelope of this day is not counted');
  elsif exists (select 1 from envelope_results where business_day = new.day and is_red) then
    perform refuse('closing_needs_explanations', 'A difference of this day has no explanation');
  elsif exists (select 1 from payments where business_day = new.day and method = 'bkash' and bkash_found is null and struck_at is null) then
    perform refuse('closing_needs_bkash_checks', 'A bKash number of this day is not checked');
  end if;
  return new;
end $$;
create trigger check_day_closing before update of books_closed_at, books_closed_by, closing_note on shop_days for each row execute function check_day_closing();

-- The figures of a day. "is_final" is false until the accounts admin closed it.
create view day_money as
select d.day, d.books_closed_at is not null as is_final,
  coalesce(sum(m.amount) filter (where m.from_place = 'customer'), 0) - coalesce(sum(m.amount) filter (where m.to_place = 'customer'), 0) as taken_in,
  coalesce(sum(case when m.to_place = 'paid_out' then m.amount when m.from_place = 'paid_out' then -m.amount end) filter (where m.what = 'refund'), 0) as refunds,
  coalesce(sum(case when m.to_place = 'paid_out' then m.amount when m.from_place = 'paid_out' then -m.amount end) filter (where m.what in ('wage', 'overtime')), 0) as wages,
  coalesce(sum(case when m.to_place = 'paid_out' then m.amount when m.from_place = 'paid_out' then -m.amount end) filter (where m.what not in ('refund', 'wage', 'overtime')), 0) as spent
from shop_days d left join money_moves m on m.business_day = d.day
group by d.day;
