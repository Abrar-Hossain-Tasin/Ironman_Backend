-- V9__ironing_pay.sql: rates, the packer's decisions, what an ironer earned. Part 3

set search_path to app;

-- One row: what an ironer gets for one cloth type, from a moment on. Set by the owner.
create table ironing_rates (
  id                uuid primary key default gen_random_uuid(),
  clothing_type_id  uuid not null references clothing_types(id),
  rate              numeric(10,2) not null check (rate > 0),
  effective_from    timestamptz not null default now(),
  effective_to      timestamptz,
  set_by            uuid not null references users(id),
  reason            text not null check (btrim(reason) <> ''),
  check (effective_to >= effective_from)
);
create unique index one_rate_at_a_time on ironing_rates(clothing_type_id) where effective_to is null;
call keep_history('ironing_rates', 'once:effective_to');

-- One row: the packer accepted a piece or sent it back. These rows are the pay count of the ironers.
create table piece_checks (
  id                bigint generated always as identity primary key,
  piece_id          uuid not null references pieces(id),
  result            text not null check (result in ('accepted', 'sent_back')),
  round             integer not null default 1 check (round > 0),   -- as in pieces
  send_to           text check (send_to in ('cleaning', 'ironing')),
  reason            text,
  ironer_id         uuid references users(id),                  -- who ironed it; empty: not ironed
  ironer_at_fault   boolean,                                    -- only for a piece that goes back
  checked_by        uuid not null references users(id),
  checked_at        timestamptz not null,
  business_day      date not null constraint counted_on_its_day check (business_day = shop_day(checked_at)),
  saved_at          timestamptz not null default now(),
  struck_at         timestamptz,                                -- wrong tap: struck out, then entered again
  struck_by         uuid references users(id),
  struck_reason     text,
  constraint sent_back_has_a_reason check ((result = 'sent_back') = (send_to is not null) and (result = 'accepted' or reason is not null)),
  constraint fault_is_answered check ((result = 'sent_back' and ironer_id is not null) = (ironer_at_fault is not null)),
  constraint struck_check_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason) in (0, 3))
);
create unique index accepted_once on piece_checks(piece_id, round) where result = 'accepted' and struck_at is null;
create index piece_checks_piece on piece_checks(piece_id);
create index piece_checks_pay on piece_checks(ironer_id, business_day) where ironer_id is not null;
call keep_history('piece_checks', 'once:struck_at', 'once:struck_by', 'once:struck_reason');

-- What each ironing earns: the rate of that moment. Nothing is stored, because rates and checks never change.
-- An empty rate means that the owner has not set one yet. It does not stop the packer, and a rate that begins earlier fills the gap.
create view ironing_pay as
select k.id as check_id, k.piece_id, k.ironer_id, k.business_day, i.clothing_type_id,
  (select r.rate from ironing_rates r where r.clothing_type_id = i.clothing_type_id and r.effective_from <= k.checked_at
    and (r.effective_to is null or r.effective_to > k.checked_at) order by r.effective_from desc limit 1) as rate
from piece_checks k join pieces p on p.id = k.piece_id join order_items i on i.id = p.order_item_id
where k.ironer_id is not null and k.ironer_at_fault is not true and k.struck_at is null;
