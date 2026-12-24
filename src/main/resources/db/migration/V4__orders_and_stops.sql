-- V4__orders_and_stops.sql: orders, their parts and lines, visits to the door, statuses, office notes. Step 1.2

-- There is only test data before the opening, so today's form goes, with every test row that hangs on it, and the final form is made new.
set search_path to app;
truncate table orders, order_items, order_tracking, coupon_redemptions, order_reviews, order_receipts, delivery_locations, order_assignments cascade;
drop table orders cascade;
drop table order_items cascade;
drop table order_tracking cascade;
drop table coupon_redemptions cascade;
drop table order_reviews cascade;
drop table order_receipts cascade;
drop table delivery_locations cascade;
drop table order_assignments cascade;

-- One row: an order.
create table orders (
  id                    uuid primary key default gen_random_uuid(),
  order_number          varchar(32) not null constraint order_number_once unique check (order_number ~ '^IRM-[0-9]{8}-[0-9]{4,}$'),
  customer_id           uuid not null references users(id),
  booked_by             uuid not null references users(id),
  booked_via            text not null check (booked_via in ('website', 'app', 'phone')),
  status                text not null default 'booked' check (status in ('booked', 'pickup_planned', 'on_the_way_to_pickup',
                          'picked_up', 'in_shop', 'sorted', 'cleaning', 'ironing', 'final_check', 'ready', 'delivery_planned',
                          'out_for_delivery', 'delivered', 'closed', 'cancelled')),
  promised_day          date not null references shop_days(day),        -- counts for the piece limit of that day; the window is in the delivery stop
  special_instructions  text,
  bag_number            text,
  bag_count             integer check (bag_count > 0),
  -- money: the numbers of the booking stay, a new price or charge does not touch them
  settings_version      integer not null references shop_settings(version),
  payment_method        text not null default 'cod' check (payment_method in ('cod', 'bkash')),
  services_total        numeric(10,2) not null check (services_total >= 0),
  delivery_charge       numeric(10,2) not null check (delivery_charge >= 0),
  extra_trip_charge     numeric(10,2) not null default 0 check (extra_trip_charge >= 0),
  discount_amount       numeric(10,2) not null default 0 check (discount_amount >= 0),
  coupon_code           varchar(64),
  discount_by           uuid references users(id),                      -- the owner, for a discount or a free order
  discount_reason       text,
  credit_amount         numeric(10,2) not null default 0 check (credit_amount >= 0),
  total_amount          numeric(10,2) not null check (total_amount >= 0),
  pay_later_asked_by    uuid references users(id),                      -- the delivery man or the office asks the owner
  pay_later_asked_at    timestamptz,
  pay_later_allowed     boolean,                                        -- the owner's answer
  pay_later_by          uuid references users(id),
  pay_later_at          timestamptz,
  pay_later_reason      text,
  -- moments
  picked_up_at          timestamptz,
  delivered_at          timestamptz,                                    -- the last piece was handed over
  closed_at             timestamptz,
  cancelled_at          timestamptz,                                    -- before pickup: free
  cancelled_by          uuid references users(id),
  cancel_reason         text,
  stopped_at            timestamptz,                                    -- cancelled after pickup: the work stops
  stopped_by            uuid references users(id),
  stop_reason           text,
  stop_agreed_at        timestamptz,                                    -- the customer saw the cost and said yes
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  version               integer not null default 0,
  constraint total_adds_up check (total_amount = services_total + delivery_charge + extra_trip_charge - discount_amount - credit_amount),
  constraint discount_has_a_name check (discount_amount = 0 or coupon_code is not null or (discount_by is not null and discount_reason is not null)),
  constraint pay_later_has_a_name check (num_nonnulls(pay_later_allowed, pay_later_by, pay_later_at, pay_later_reason) in (0, 4)),
  constraint picked_up_has_a_time check ((picked_up_at is null) = (status in ('booked', 'pickup_planned', 'on_the_way_to_pickup', 'cancelled'))),
  constraint delivered_has_a_time check ((delivered_at is null) = (status not in ('delivered', 'closed'))),
  constraint closed_has_a_time check ((closed_at is null) = (status <> 'closed')),
  constraint cancelled_has_a_time check ((cancelled_at is null) = (status <> 'cancelled')),
  constraint stopped_only_after_pickup check (stopped_at is null or (picked_up_at is not null and stopped_by is not null and stop_reason is not null)),
  constraint stopped_needs_a_yes check (stopped_at is null or stop_agreed_at is not null
    or status in ('picked_up', 'in_shop', 'sorted', 'cleaning', 'ironing', 'final_check'))
);
create index orders_customer on orders(customer_id, created_at desc);
create index orders_newest on orders(created_at desc);
create index orders_promised on orders(promised_day);
create index orders_active on orders(status) where status not in ('closed', 'cancelled');
create trigger ensure_day before insert or update of promised_day on orders for each row execute function ensure_day('promised_day');
create trigger set_updated_at before update on orders for each row execute function set_updated_at();
call keep_rows('orders', 'id', 'order_number', 'customer_id', 'booked_by', 'settings_version', 'created_at');
alter table change_log add foreign key (order_id) references orders(id);
alter table client_actions add foreign key (order_id) references orders(id);

-- One row: the washing and ironing, or the dry cleaning, of an order. The parts move on their own.
create table order_parts (
  id          uuid primary key default gen_random_uuid(),
  order_id    uuid not null references orders(id),
  kind        text not null check (kind in ('laundry', 'dry_cleaning')),
  step        text not null default 'waiting' check (step in ('waiting', 'sorted', 'cleaning', 'ironing', 'final_check', 'ready')),
  ironer_id   uuid references users(id),
  step_since  timestamptz not null default now(),
  version     integer not null default 0,
  unique (order_id, kind),
  unique (id, order_id),
  constraint ironing_has_a_name check (step <> 'ironing' or ironer_id is not null)
);
create index order_parts_ironer on order_parts(ironer_id) where step = 'ironing';

-- One row: a booked line, for example two shirts, wash and iron, on hangers. A line added at the door has quantity 0.
create table order_items (
  id                   uuid primary key default gen_random_uuid(),
  order_id             uuid not null references orders(id),
  part_id              uuid not null,
  line_number          integer not null check (line_number > 0),       -- the same order on every screen
  service_category_id  uuid not null references service_categories(id),
  clothing_type_id     uuid not null references clothing_types(id),
  quantity             integer not null check (quantity >= 0),
  unit_price           numeric(10,2) not null check (unit_price > 0),   -- copied at booking, never changes
  finish               text not null default 'fold' check (finish in ('hanger', 'fold')),
  notes                text,                                            -- the customer's words
  unique (id, order_id),
  unique (order_id, line_number),
  foreign key (part_id, order_id) references order_parts(id, order_id)
);
create index order_items_part on order_items(part_id);
call keep_history('order_items', 'clear:notes');

-- One row: one visit to the door, with its own copy of the address. Moving it changes the row (old values and name in change_log).
-- A missed visit stays, the next one is a new row.
create table stops (
  id                uuid primary key default gen_random_uuid(),
  order_id          uuid not null references orders(id),
  kind              text not null check (kind in ('pickup', 'delivery')),
  trip_number       integer not null default 1 check (trip_number > 0),  -- pickups and deliveries are counted separately
  day               date not null references shop_days(day),
  window_id         integer not null references time_windows(id),
  delivery_man_id   uuid references users(id),
  state             text not null default 'open' check (state in ('open', 'planned', 'on_the_way', 'arrived',
                      'done', 'nobody_home', 'not_paid', 'cancelled')),
  charge            numeric(10,2) not null default 0,                     -- 40 taka from the third trip on
  shop_at_fault     boolean not null default false,                       -- came outside the window or did not call: next trip is free
  -- copy of the address at the moment of booking or moving
  contact_name      text not null,
  contact_phone     text,
  address_line1     text not null,
  address_line2     text,
  area_id           uuid not null references areas(id),
  city              text not null default 'Dhaka',
  postal_code       text,
  latitude          numeric(10,7),
  longitude         numeric(10,7),
  contact_way       text not null default 'message' check (contact_way in ('message', 'call', 'no_bell')),
  people            text[] not null default '{}',
  -- what happened
  on_the_way_at     timestamptz,
  arrived_at        timestamptz,
  first_call_at     timestamptz,
  second_call_at    timestamptz,
  finished_at       timestamptz,
  finished_latitude   numeric(10,7),                                      -- where the delivery man stood
  finished_longitude  numeric(10,7),
  received_by_name  text,                                                 -- who took the parcel at the door
  less_paid_reason  text check (btrim(less_paid_reason) <> ''),           -- a phone without internet handed it over for less than was due: why
  created_at        timestamptz not null default now(),
  updated_at        timestamptz not null default now(),
  version           integer not null default 0,
  unique (order_id, kind, trip_number),
  unique (id, order_id),
  constraint stop_has_a_man check (state in ('open', 'cancelled') or delivery_man_id is not null),
  constraint third_trip_costs check (charge = 0 or (charge > 0 and trip_number >= 3)),
  constraint finished_has_a_time check ((finished_at is null) = (state in ('open', 'planned', 'on_the_way', 'arrived', 'cancelled'))),
  constraint nobody_home_needs_two_calls check (state <> 'nobody_home' or second_call_at is not null or shop_at_fault),
  constraint delivered_to_a_name check (kind = 'pickup' or state <> 'done' or received_by_name is not null),
  constraint only_deliveries_are_unpaid check (kind = 'delivery' or (state <> 'not_paid' and less_paid_reason is null))
);
-- an order has one open pickup and one open delivery at most
create unique index one_open_stop on stops(order_id, kind) where state in ('open', 'planned', 'on_the_way', 'arrived');
create index stops_of_a_man on stops(delivery_man_id, day) where state in ('planned', 'on_the_way', 'arrived');
create index stops_of_a_window on stops(day, window_id);
create trigger ensure_day before insert or update of day on stops for each row execute function ensure_day('day');
create trigger set_updated_at before update on stops for each row execute function set_updated_at();
call keep_rows('stops', 'id', 'order_id', 'kind', 'trip_number', 'created_at');
alter table client_actions add foreign key (stop_id, order_id) references stops(id, order_id);

-- Room on the day: counted when an order is booked or moved, never when the shift lead lowers the limit.
-- The day's row is the lock: the second of two bookings waits, then counts again.
create function check_day_has_room() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare d shop_days; booked integer;
begin
  if new.picked_up_at is not null or new.status = 'cancelled' or (tg_op = 'UPDATE' and new.promised_day = old.promised_day) then return null; end if;
  select * into d from shop_days where day = new.promised_day for no key update;
  if not d.is_open then perform refuse('day_is_off', format('The shop is closed on %s', d.day)); end if;
  select coalesce(sum(i.quantity), 0) into booked
  from orders o join order_items i on i.order_id = o.id
  where o.promised_day = new.promised_day and o.status <> 'cancelled';
  if booked > d.piece_limit then
    perform refuse('day_is_full', format('%s pieces on %s, but only %s fit', booked, d.day, d.piece_limit));
  end if;
  return null;
end $$;
create constraint trigger day_has_room after insert or update of promised_day on orders
  deferrable initially deferred for each row execute function check_day_has_room();

create function check_window_has_room() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare most integer; taken integer; is_day_open boolean;
begin
  if new.state not in ('open', 'planned') or (tg_op = 'UPDATE' and (new.day, new.window_id) = (old.day, old.window_id)) then return null; end if;
  select is_open into is_day_open from shop_days where day = new.day for no key update;
  if not is_day_open then perform refuse('day_is_off', format('The shop is closed on %s', new.day)); end if;
  select max_stops into most from time_windows where id = new.window_id;
  select count(*) into taken from stops where day = new.day and window_id = new.window_id and state <> 'cancelled';
  if taken > most then
    perform refuse('window_is_full', format('%s stops in window %s on %s, but only %s fit', taken, new.window_id, new.day, most));
  end if;
  return null;
end $$;
create constraint trigger window_has_room after insert or update of day, window_id on stops
  deferrable initially deferred for each row execute function check_window_has_room();

-- One row: an order or one of its parts got a new status. The customer sees these rows.
create table order_tracking (
  id            uuid primary key default gen_random_uuid(),
  order_id      uuid not null references orders(id),
  part          text check (part in ('laundry', 'dry_cleaning')),        -- empty: the whole order
  status        text not null,
  description   text,
  updated_by    uuid references users(id),                               -- empty: the system
  actor_role    text,
  location_lat  numeric(10,7),
  location_lng  numeric(10,7),
  "timestamp"   timestamptz not null default now(),                      -- when it happened, also for a phone that was offline
  saved_at      timestamptz not null default now()
);
create index order_tracking_order on order_tracking(order_id, "timestamp");
call keep_history('order_tracking');

-- One row: a note of the office for the staff, for example for the evening shift. Customers never see it.
create table order_notes (
  id           uuid primary key default gen_random_uuid(),
  order_id     uuid not null references orders(id),
  written_by   uuid not null references users(id),
  body         text not null check (btrim(body) <> ''),
  created_at   timestamptz not null default now()
);
create index order_notes_order on order_notes(order_id);
call keep_history('order_notes');

-- One row: a coupon was used on an order.
create table coupon_redemptions (
  id               uuid primary key default gen_random_uuid(),
  coupon_id        uuid not null references coupons(id),
  order_id         uuid not null unique references orders(id),
  customer_id      uuid not null references users(id),
  discount_amount  numeric(10,2) not null,
  redeemed_at      timestamptz not null default now()
);
create index coupon_redemptions_customer on coupon_redemptions(coupon_id, customer_id);

-- One row: the stars and words of a customer about an order.
create table order_reviews (
  id               uuid primary key default gen_random_uuid(),
  order_id         uuid not null unique references orders(id),
  customer_id      uuid not null references users(id),
  delivery_man_id  uuid references users(id),
  overall_rating   integer not null check (overall_rating between 1 and 5),
  service_rating   integer check (service_rating between 1 and 5),
  delivery_rating  integer check (delivery_rating between 1 and 5),
  comment          text,
  created_at       timestamptz not null default now()
);
create index order_reviews_delivery_man on order_reviews(delivery_man_id, created_at desc);

-- One row: the receipt number of an order. The PDF is made new each time.
create table order_receipts (
  id              uuid primary key default gen_random_uuid(),
  order_id        uuid not null unique references orders(id),
  receipt_number  varchar(32) not null unique check (receipt_number ~ '^REC-[0-9]{8}-[0-9]{4,}$'),
  generated_at    timestamptz not null default now(),
  generated_by    uuid references users(id)
);
call keep_history('order_receipts');

-- One row: where a delivery man is now. Today only in the code. The old place is overwritten.
create table delivery_locations (
  id               uuid primary key default gen_random_uuid(),
  delivery_man_id  uuid not null unique references users(id),
  order_id         uuid references orders(id),
  latitude         numeric(10,7) not null,
  longitude        numeric(10,7) not null,
  accuracy         numeric(8,2),
  updated_at       timestamptz not null default now()
);
grant delete on delivery_locations to ironman_app;

-- These tables point to the new ones. Most of them are made new themselves in a later file.
alter table order_issues add constraint order_issues_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE;
alter table payment_audit_events add constraint payment_audit_events_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id);
alter table payment_webhook_events add constraint payment_webhook_events_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id);
alter table payments add constraint payments_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE;
alter table refunds add constraint refunds_order_id_fkey FOREIGN KEY (order_id) REFERENCES orders(id) ON DELETE CASCADE;
