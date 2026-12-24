-- V3__prices_areas_days.sql: areas, addresses, price list, numbers of the shop, windows, days, coupons. Step 1.1

-- There is only test data before the opening, so today's form goes, with every test row that hangs on it, and the final form is made new.
set search_path to app;
truncate table addresses, service_categories, clothing_types, service_pricing, coupons cascade;
drop table addresses cascade;
drop table service_categories cascade;
drop table clothing_types cascade;
drop table service_pricing cascade;
drop table coupons cascade;

-- One row: an area we serve.
create table areas (
  id                      uuid primary key default gen_random_uuid(),
  name                    text not null unique,
  name_bn                 text not null unique,
  usual_delivery_man_id   uuid references users(id),
  is_active               boolean not null default true,
  display_order           integer not null default 0,
  created_at              timestamptz not null default now(),
  updated_at              timestamptz not null default now()
);
create trigger set_updated_at before update on areas for each row execute function set_updated_at();

-- One row: an address in a customer's address book. Orders keep their own copy (in stops), so it can be changed or deleted.
create table addresses (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null references users(id),
  label          text not null default 'Home',
  address_line1  text not null,
  address_line2  text,
  area_id        uuid not null references areas(id),
  city           text not null default 'Dhaka',
  postal_code    text,
  latitude       numeric(10,7),
  longitude      numeric(10,7),
  contact_way    text not null default 'message' check (contact_way in ('message', 'call', 'no_bell')),
  people         text[] not null default '{}',             -- who else may hand over and receive
  is_default     boolean not null default false,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now()
);
create index addresses_user on addresses(user_id);
create unique index one_default_address on addresses(user_id) where is_default;
create trigger set_updated_at before update on addresses for each row execute function set_updated_at();
grant delete on addresses to ironman_app;

-- One row: a service. The flags say which steps it needs.
create table service_categories (
  id              uuid primary key default gen_random_uuid(),
  code            text not null unique,
  name            text not null unique,
  name_bn         text not null unique,
  description     text,
  description_bn  text,
  part            text not null check (part in ('laundry', 'dry_cleaning')),
  needs_cleaning  boolean not null,
  needs_ironing   boolean not null,
  service_days    integer not null check (service_days between 1 and 30),   -- set by the shift lead
  icon_url        text,
  is_active       boolean not null default true,
  display_order   integer not null default 0,
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now(),
  check (needs_cleaning or needs_ironing)
);
create trigger set_updated_at before update on service_categories for each row execute function set_updated_at();

-- One row: a cloth type.
create table clothing_types (
  id              uuid primary key default gen_random_uuid(),
  name            text not null unique,
  name_bn         text not null unique,
  always_photo    boolean not null default false,          -- saree, silk, wool: photographed before any work
  icon_url        text,
  is_active       boolean not null default true,
  display_order   integer not null default 0,
  created_at      timestamptz not null default now(),
  updated_at      timestamptz not null default now()
);
create trigger set_updated_at before update on clothing_types for each row execute function set_updated_at();

-- One row: the price of one service for one cloth type, from a moment on. A new price ends the old row and adds a row.
-- No open row means "not offered".
create table service_pricing (
  id                   uuid primary key default gen_random_uuid(),
  service_category_id  uuid not null references service_categories(id),
  clothing_type_id     uuid not null references clothing_types(id),
  price                numeric(10,2) not null constraint price_above_zero check (price > 0),
  currency             varchar(3) not null default 'BDT',
  effective_from       timestamptz not null default now(),
  effective_to         timestamptz,
  set_by_admin_id      uuid references users(id),          -- empty: the first price list
  reason               text not null check (btrim(reason) <> ''),
  check (effective_to >= effective_from)
);
create unique index one_price_at_a_time on service_pricing(service_category_id, clothing_type_id) where effective_to is null;
call keep_history('service_pricing', 'once:effective_to');

-- One row: all numbers of the shop from a moment on. The highest version counts. An order remembers its version,
-- so it keeps the numbers it was booked with. Two people who change something at once: the second gets "try again".
create table shop_settings (
  version              integer primary key check (version > 0),
  delivery_charge      numeric(10,2) not null check (delivery_charge >= 0),
  free_delivery_from   numeric(10,2) not null check (free_delivery_from >= 0),
  extra_trip_charge    numeric(10,2) not null check (extra_trip_charge >= 0),
  credit_limit         numeric(10,2) not null check (credit_limit >= 0),      -- most that the operations admin gives
  credit_days          integer not null check (credit_days > 0),
  loss_factor          integer not null check (loss_factor > 0),              -- 10 times the service charge
  claim_hours          integer not null check (claim_hours > 0),              -- to report, to answer, to search
  change_amount        numeric(10,2) not null check (change_amount >= 0),     -- a delivery man starts with it
  default_piece_limit  integer not null check (default_piece_limit > 0),
  weekly_day_off       integer check (weekly_day_off between 0 and 6),       -- 0 is Sunday; empty: none
  bkash_number         text,
  shop_phone           text,
  shop_email           text,
  changed_at           timestamptz not null default now(),
  changed_by           uuid references users(id),                             -- empty: the first numbers
  reason               text not null check (btrim(reason) <> '')
);
call keep_history('shop_settings');

-- One row: a window of two hours, the same every day.
create table time_windows (
  id          integer primary key,
  starts_at   time not null,
  ends_at     time not null,
  max_stops   integer not null check (max_stops > 0),      -- pickups and deliveries together
  is_active   boolean not null default true,
  check (ends_at > starts_at)
);
call keep_rows('time_windows', 'id', 'starts_at', 'ends_at');

-- One row: a day of the shop: open or not, how many pieces it can finish, and whether its money is closed.
create table shop_days (
  day              date primary key,
  is_open          boolean not null default true,
  closed_note      text,
  piece_limit      integer not null check (piece_limit >= 0),   -- may be set lower than what is already booked
  books_closed_at  timestamptz,
  books_closed_by  uuid references users(id),
  closing_note     text,
  version          integer not null default 0,                 -- the shift lead and the accounts admin work on the same row
  check ((books_closed_at is null) = (books_closed_by is null))
);

-- Adds a missing day with the usual limit.
create function open_day(d date) returns void language sql set search_path = app, pg_temp as $$
  insert into shop_days (day, is_open, piece_limit)
  select d, s.weekly_day_off is distinct from extract(dow from d)::integer, s.default_piece_limit
  from shop_settings s order by s.version desc limit 1
  on conflict (day) do nothing
$$;

create function ensure_day() returns trigger language plpgsql set search_path = app, pg_temp as $$
begin
  perform open_day((to_jsonb(new) ->> tg_argv[0])::date);
  return new;
end $$;

-- One row: the last order or receipt number of a day.
create table daily_numbers (
  kind         text not null check (kind in ('order', 'receipt')),
  day          date not null,
  last_number  integer not null check (last_number > 0),
  primary key (kind, day)
);

-- The next number in today's form: IRM-20261224-0001, REC-20261224-0001. Two bookings at once wait for each other.
create function next_number(what text, moment timestamptz default now()) returns text
  language plpgsql set search_path = app, pg_temp as $$
declare n integer; d date := shop_day(moment);
begin
  insert into daily_numbers as x (kind, day, last_number) values (what, d, 1)
  on conflict (kind, day) do update set last_number = x.last_number + 1
  returning last_number into n;
  return case what when 'order' then 'IRM-' else 'REC-' end || to_char(d, 'YYYYMMDD') || '-'
    || lpad(n::text, greatest(4, length(n::text)), '0');
end $$;

-- One row: a coupon. New: who made it, and the counter can never pass the maximum.
create table coupons (
  id                   uuid primary key default gen_random_uuid(),
  code                 varchar(64) not null unique,
  description          text,
  discount_type        text not null check (discount_type in ('percent', 'fixed')),
  discount_value       numeric(10,2) not null check (discount_value > 0),
  min_order_amount     numeric(10,2) not null default 0,
  max_discount_amount  numeric(10,2),
  valid_from           timestamptz,
  valid_to             timestamptz,
  max_uses             integer,
  current_uses         integer not null default 0,
  max_uses_per_user    integer not null default 1,
  is_active            boolean not null default true,
  created_by           uuid references users(id),
  created_at           timestamptz not null default now(),
  updated_at           timestamptz not null default now(),
  constraint coupon_percent_up_to_100 check (discount_type <> 'percent' or discount_value <= 100),
  constraint coupon_is_used_up check (max_uses is null or current_uses <= max_uses)
);
create trigger set_updated_at before update on coupons for each row execute function set_updated_at();

-- First data. The prices are the ones in the project's files (REQUIREMENTS.md 4.1). They can be changed in the admin panel.
insert into service_categories (code, name, name_bn, description, description_bn, part, needs_cleaning, needs_ironing, service_days, display_order) values
  ('wash',      'Wash',      'ধোয়া',            'Everyday washing with careful sorting and folding.', 'যত্ন করে বাছাই, ধোয়া ও ভাঁজ।',      'laundry',      true,  false, 2, 1),
  ('dry_clean', 'Dry Clean', 'ড্রাই ক্লিন',        'Gentle dry cleaning for premium garments.',          'দামি কাপড়ের জন্য কোমল ড্রাই ক্লিন।',  'dry_cleaning', true,  true,  3, 2),
  ('iron',      'Iron',      'ইস্ত্রি',            'Sharp pressing and crease care.',                    'নিখুঁত ইস্ত্রি।',                     'laundry',      false, true,  1, 3),
  ('wash_iron', 'Wash+Iron', 'ধোয়া ও ইস্ত্রি',     'Complete washing and pressing bundle.',              'ধোয়া ও ইস্ত্রি একসাথে।',              'laundry',      true,  true,  2, 4),
  ('steam',     'Steam',     'স্টিম',            'Steam refresh for delicate garments.',               'নরম কাপড়ের জন্য স্টিম।',              'laundry',      false, true,  1, 5);

insert into clothing_types (name, name_bn, always_photo, display_order) values
  ('Shirt', 'শার্ট', false, 1), ('Pant', 'প্যান্ট', false, 2), ('Pajama', 'পাজামা', false, 3), ('Saree', 'শাড়ি', true, 4),
  ('Suit', 'স্যুট', false, 5), ('Shoe', 'জুতা', false, 6), ('Jacket', 'জ্যাকেট', false, 7);

insert into service_pricing (service_category_id, clothing_type_id, price, reason)
select s.id, c.id, x.price, 'First price list, from the project'
from (values ('wash',      array[ 35,  40,  35,  90, 180,  120,  85]),
             ('iron',      array[ 20,  25,  20,  60, 120, null,  55]),
             ('wash_iron', array[ 50,  60,  50, 135, 260, null, 125]),
             ('dry_clean', array[120, 140, 100, 250, 400,  180, 220]),
             ('steam',     array[ 30,  35,  30,  80, 150, null,  70])) p(code, prices)
cross join lateral unnest(p.prices) with ordinality x(price, place)
join service_categories s on s.code = p.code
join clothing_types c on c.display_order = x.place
where x.price is not null;

-- change_amount and default_piece_limit are examples until the owner gives the real numbers.
insert into shop_settings (version, delivery_charge, free_delivery_from, extra_trip_charge, credit_limit, credit_days,
  loss_factor, claim_hours, change_amount, default_piece_limit, reason)
values (1, 40, 300, 40, 100, 90, 10, 48, 500, 250, 'First numbers, from REQUIREMENTS.md');

insert into time_windows (id, starts_at, ends_at, max_stops) values
  (1, '10:00', '12:00', 20), (2, '14:00', '16:00', 20), (3, '16:00', '18:00', 20), (4, '18:00', '20:00', 20), (5, '20:00', '22:00', 20);

-- These tables point to the new ones. Most of them are made new themselves in a later file.
alter table coupon_redemptions add constraint coupon_redemptions_coupon_id_fkey FOREIGN KEY (coupon_id) REFERENCES coupons(id) ON DELETE CASCADE;
alter table order_items add constraint order_items_clothing_type_id_fkey FOREIGN KEY (clothing_type_id) REFERENCES clothing_types(id);
alter table order_items add constraint order_items_service_category_id_fkey FOREIGN KEY (service_category_id) REFERENCES service_categories(id);
alter table orders add constraint orders_delivery_address_id_fkey FOREIGN KEY (delivery_address_id) REFERENCES addresses(id);
alter table orders add constraint orders_pickup_address_id_fkey FOREIGN KEY (pickup_address_id) REFERENCES addresses(id);
