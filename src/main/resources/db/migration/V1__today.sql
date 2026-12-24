-- V1__today.sql: today's 23 tables in the schema "app", so that today's backend runs on a database that is made only from files. Step 0.3
-- Made from the six files in supabase/migrations, without the parts that only Supabase knows, and from what only the code knew.
-- Before the first run, once and by hand: the roles ironman_app and ironman_backend (see DATABASE_DESIGN.md).

create schema if not exists app;
set search_path to app, public, extensions;

-- The backend signs in as a second database user that belongs to this role. It can read, add and change rows.
-- It cannot delete history, empty a table, change a table or switch a trigger off. Flyway uses the owner of the tables.
do $$ begin
  if not exists (select 1 from pg_roles where rolname = 'ironman_app') then create role ironman_app nologin; end if;
end $$;
grant usage on schema app to ironman_app;
alter default privileges in schema app grant select, insert, update on tables to ironman_app;
alter default privileges in schema app grant usage on sequences to ironman_app;

-- The two roles behind Supabase's public key. They exist only on Supabase.
do $$ declare r text; begin
  foreach r in array array['anon', 'authenticated'] loop
    if exists (select 1 from pg_roles where rolname = r) then execute format('revoke all on schema app from %I', r); end if;
  end loop;
end $$;

-- Today an e-mail address is the same in small and capital letters because of this type. V2 needs it no more.
do $$ begin
  if not exists (select 1 from pg_extension where extname = 'citext') then create extension citext with schema app; end if;
end $$;

-- From supabase/migrations/202605050001_initial_schema.sql
do $$ begin
  create type app.user_role as enum ('admin','customer','delivery_man','wash_man','iron_man','dry_clean_man');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.order_status as enum (
    'pending',
    'confirmed',
    'pickup_assigned',
    'picked_up',
    'in_wash',
    'wash_complete',
    'in_dry_clean',
    'dry_clean_complete',
    'waiting_for_iron',
    'in_iron',
    'iron_complete',
    'ready',
    'delivery_assigned',
    'out_for_delivery',
    'delivered',
    'cancelled'
  );
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.payment_method as enum ('cod','online');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.payment_status as enum ('pending','paid','partial');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.assignment_type as enum ('pickup','delivery','wash','iron','dry_clean');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.assignment_status as enum ('pending','accepted','in_progress','completed','rejected');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.payment_type as enum ('cod_pickup','cod_delivery','advance','partial');
exception when duplicate_object then null; end $$;
create or replace function app.set_updated_at()
returns trigger
language plpgsql
as $$
begin
  new.updated_at = now();
  return new;
end;
$$;
create table if not exists app.users (
  id uuid primary key default gen_random_uuid(),
  full_name text not null,
  email citext not null unique,
  phone text not null,
  password_hash text not null,
  role app.user_role not null default 'customer',
  profile_picture_url text,
  is_active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists app.addresses (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references app.users(id) on delete cascade,
  label text not null default 'Home',
  address_line1 text not null,
  address_line2 text,
  area text not null,
  city text not null,
  postal_code text,
  latitude numeric(10,7),
  longitude numeric(10,7),
  is_default boolean not null default false,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists app.customer_profiles (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null unique references app.users(id) on delete cascade,
  default_address_id uuid references app.addresses(id) on delete set null,
  preferred_pickup_time time,
  preferred_delivery_time time,
  total_orders integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists app.service_categories (
  id uuid primary key default gen_random_uuid(),
  name text not null unique,
  description text,
  icon_url text,
  is_active boolean not null default true,
  display_order integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists app.clothing_types (
  id uuid primary key default gen_random_uuid(),
  name text not null unique,
  icon_url text,
  is_active boolean not null default true,
  display_order integer not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create table if not exists app.service_pricing (
  id uuid primary key default gen_random_uuid(),
  service_category_id uuid not null references app.service_categories(id),
  clothing_type_id uuid not null references app.clothing_types(id),
  price numeric(10,2) not null check (price >= 0),
  currency varchar(3) not null default 'BDT',
  effective_from date not null default current_date,
  effective_to date,
  set_by_admin_id uuid references app.users(id) on delete set null,
  is_current boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create unique index if not exists uq_service_pricing_current
  on app.service_pricing(service_category_id, clothing_type_id)
  where is_current = true;
create table if not exists app.orders (
  id uuid primary key default gen_random_uuid(),
  order_number varchar(32) not null unique,
  customer_id uuid not null references app.users(id),
  pickup_address_id uuid not null references app.addresses(id),
  delivery_address_id uuid not null references app.addresses(id),
  preferred_pickup_date date not null,
  preferred_pickup_time_slot varchar(32) not null,
  preferred_delivery_date date not null,
  preferred_delivery_time_slot varchar(32) not null,
  special_instructions text,
  status app.order_status not null default 'pending',
  payment_method app.payment_method not null default 'cod',
  payment_status app.payment_status not null default 'pending',
  total_amount numeric(10,2) not null default 0,
  paid_amount numeric(10,2) not null default 0,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists idx_orders_customer_status on app.orders(customer_id, status);
create index if not exists idx_orders_created_at on app.orders(created_at desc);
create table if not exists app.order_items (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references app.orders(id) on delete cascade,
  clothing_type_id uuid not null references app.clothing_types(id),
  service_category_id uuid not null references app.service_categories(id),
  quantity integer not null check (quantity > 0),
  unit_price numeric(10,2) not null check (unit_price >= 0),
  subtotal numeric(10,2) not null check (subtotal >= 0),
  notes text
);
create table if not exists app.order_tracking (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references app.orders(id) on delete cascade,
  status varchar(64) not null,
  status_label varchar(128) not null,
  description text,
  updated_by uuid references app.users(id) on delete set null,
  location_lat numeric(10,7),
  location_lng numeric(10,7),
  timestamp timestamptz not null default now()
);
create index if not exists idx_order_tracking_order_time on app.order_tracking(order_id, timestamp);
create table if not exists app.order_assignments (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references app.orders(id) on delete cascade,
  assigned_to uuid not null references app.users(id),
  assignment_type app.assignment_type not null,
  assigned_by uuid references app.users(id) on delete set null,
  assigned_at timestamptz not null default now(),
  accepted_at timestamptz,
  completed_at timestamptz,
  status app.assignment_status not null default 'pending',
  notes text
);
create index if not exists idx_assignments_assignee_status on app.order_assignments(assigned_to, status);
create table if not exists app.payments (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references app.orders(id) on delete cascade,
  collected_by uuid references app.users(id) on delete set null,
  amount numeric(10,2) not null check (amount > 0),
  payment_type app.payment_type not null,
  collected_at timestamptz not null default now(),
  notes text,
  is_verified boolean not null default false,
  verified_by uuid references app.users(id) on delete set null,
  verified_at timestamptz
);
create index if not exists idx_payments_order on app.payments(order_id);
create index if not exists idx_payments_collector_time on app.payments(collected_by, collected_at desc);
create table if not exists app.notifications (
  id uuid primary key default gen_random_uuid(),
  user_id uuid not null references app.users(id) on delete cascade,
  title text not null,
  body text not null,
  type text not null,
  reference_id uuid,
  is_read boolean not null default false,
  created_at timestamptz not null default now()
);
create index if not exists idx_notifications_user_unread on app.notifications(user_id, is_read, created_at desc);
drop trigger if exists trg_users_updated_at on app.users;
create trigger trg_users_updated_at before update on app.users
for each row execute function app.set_updated_at();
drop trigger if exists trg_addresses_updated_at on app.addresses;
create trigger trg_addresses_updated_at before update on app.addresses
for each row execute function app.set_updated_at();
drop trigger if exists trg_customer_profiles_updated_at on app.customer_profiles;
create trigger trg_customer_profiles_updated_at before update on app.customer_profiles
for each row execute function app.set_updated_at();
drop trigger if exists trg_service_categories_updated_at on app.service_categories;
create trigger trg_service_categories_updated_at before update on app.service_categories
for each row execute function app.set_updated_at();
drop trigger if exists trg_clothing_types_updated_at on app.clothing_types;
create trigger trg_clothing_types_updated_at before update on app.clothing_types
for each row execute function app.set_updated_at();
drop trigger if exists trg_service_pricing_updated_at on app.service_pricing;
create trigger trg_service_pricing_updated_at before update on app.service_pricing
for each row execute function app.set_updated_at();
drop trigger if exists trg_orders_updated_at on app.orders;
create trigger trg_orders_updated_at before update on app.orders
for each row execute function app.set_updated_at();
insert into app.service_categories (name, description, display_order)
values
  ('Wash', 'Everyday washing with careful sorting and folding.', 1),
  ('Dry Clean', 'Gentle dry cleaning for premium garments.', 2),
  ('Iron', 'Sharp pressing and crease care.', 3),
  ('Wash+Iron', 'Complete washing and pressing bundle.', 4),
  ('Steam', 'Steam refresh for delicate garments.', 5)
on conflict (name) do update set
  description = excluded.description,
  display_order = excluded.display_order,
  is_active = true;
insert into app.clothing_types (name, display_order)
values
  ('Shirt', 1),
  ('Pant', 2),
  ('Pajama', 3),
  ('Saree', 4),
  ('Suit', 5),
  ('Shoe', 6),
  ('Jacket', 7)
on conflict (name) do update set
  display_order = excluded.display_order,
  is_active = true;
insert into app.service_pricing (service_category_id, clothing_type_id, price, currency, effective_from, is_current)
select
  sc.id,
  ct.id,
  case
    when sc.name = 'Wash' then case ct.name when 'Shirt' then 35 when 'Pant' then 40 when 'Pajama' then 35 when 'Saree' then 90 when 'Suit' then 180 when 'Shoe' then 120 else 85 end
    when sc.name = 'Iron' then case ct.name when 'Shirt' then 20 when 'Pant' then 25 when 'Pajama' then 20 when 'Saree' then 60 when 'Suit' then 120 when 'Shoe' then 0 else 55 end
    when sc.name = 'Wash+Iron' then case ct.name when 'Shirt' then 50 when 'Pant' then 60 when 'Pajama' then 50 when 'Saree' then 135 when 'Suit' then 260 when 'Shoe' then 0 else 125 end
    when sc.name = 'Dry Clean' then case ct.name when 'Shirt' then 120 when 'Pant' then 140 when 'Pajama' then 100 when 'Saree' then 250 when 'Suit' then 400 when 'Shoe' then 180 else 220 end
    when sc.name = 'Steam' then case ct.name when 'Shirt' then 30 when 'Pant' then 35 when 'Pajama' then 30 when 'Saree' then 80 when 'Suit' then 150 when 'Shoe' then 0 else 70 end
    else 0
  end,
  'BDT',
  current_date,
  true
from app.service_categories sc
cross join app.clothing_types ct
where not (
  ct.name = 'Shoe' and sc.name in ('Iron', 'Wash+Iron', 'Steam')
)
on conflict do nothing;

-- From supabase/migrations/202605120001_cod_dual_confirmation.sql
do $$ begin
  create type app.cod_confirmation_status as enum (
    'pending',
    'customer_confirmed',
    'delivery_confirmed'
  );
exception when duplicate_object then null; end $$;
alter table app.orders
  add column if not exists cod_confirmation_status app.cod_confirmation_status
    not null default 'pending';
alter table app.orders
  add column if not exists customer_confirmed_at timestamptz;
alter table app.orders
  add column if not exists delivery_confirmed_at timestamptz;
create index if not exists idx_orders_cod_confirmation_status
  on app.orders(cod_confirmation_status)
  where payment_method = 'cod';

-- From supabase/migrations/202605120002_order_receipts.sql
create table if not exists app.order_receipts (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null unique references app.orders(id) on delete cascade,
  receipt_number varchar(32) not null unique,
  generated_at timestamptz not null default now(),
  file_path text,
  generated_by uuid references app.users(id) on delete set null
);
create index if not exists idx_order_receipts_generated_at
  on app.order_receipts(generated_at desc);

-- From supabase/migrations/202605120003_tier1_features.sql
alter type app.order_status add value if not exists 'delivery_failed';
alter type app.order_status add value if not exists 'returned';
alter type app.order_status add value if not exists 'disputed';
alter type app.payment_method add value if not exists 'bkash';
alter type app.payment_method add value if not exists 'nagad';
alter type app.payment_method add value if not exists 'rocket';
alter type app.payment_method add value if not exists 'card';
do $$ begin
  create type app.issue_type as enum ('damage','missing','wrong_item','late','other');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.issue_status as enum ('open','in_review','resolved','rejected');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.discount_type as enum ('percent','fixed');
exception when duplicate_object then null; end $$;
do $$ begin
  create type app.refund_status as enum ('pending','processed','failed');
exception when duplicate_object then null; end $$;
alter table app.order_tracking
  add column if not exists actor_role app.user_role;
alter table app.order_items
  add column if not exists actual_quantity integer;
alter table app.orders
  add column if not exists discount_amount numeric(10,2) not null default 0;
alter table app.orders
  add column if not exists coupon_code varchar(64);
create table if not exists app.order_issues (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references app.orders(id) on delete cascade,
  reported_by uuid not null references app.users(id) on delete restrict,
  issue_type app.issue_type not null,
  description text not null,
  photo_urls text,
  status app.issue_status not null default 'open',
  resolution_notes text,
  refund_amount numeric(10,2),
  resolved_by uuid references app.users(id) on delete set null,
  created_at timestamptz not null default now(),
  resolved_at timestamptz
);
create index if not exists idx_order_issues_order on app.order_issues(order_id);
create index if not exists idx_order_issues_status on app.order_issues(status, created_at desc);
create table if not exists app.order_reviews (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null unique references app.orders(id) on delete cascade,
  customer_id uuid not null references app.users(id) on delete cascade,
  delivery_man_id uuid references app.users(id) on delete set null,
  overall_rating integer not null check (overall_rating between 1 and 5),
  service_rating integer check (service_rating between 1 and 5),
  delivery_rating integer check (delivery_rating between 1 and 5),
  comment text,
  created_at timestamptz not null default now()
);
create index if not exists idx_order_reviews_delivery_man
  on app.order_reviews(delivery_man_id, created_at desc);
create table if not exists app.coupons (
  id uuid primary key default gen_random_uuid(),
  code varchar(64) not null unique,
  description text,
  discount_type app.discount_type not null,
  discount_value numeric(10,2) not null check (discount_value > 0),
  min_order_amount numeric(10,2) not null default 0,
  max_discount_amount numeric(10,2),
  valid_from timestamptz,
  valid_to timestamptz,
  max_uses integer,
  current_uses integer not null default 0,
  max_uses_per_user integer not null default 1,
  is_active boolean not null default true,
  created_at timestamptz not null default now(),
  updated_at timestamptz not null default now()
);
create index if not exists idx_coupons_active_code on app.coupons(is_active, code);
create table if not exists app.coupon_redemptions (
  id uuid primary key default gen_random_uuid(),
  coupon_id uuid not null references app.coupons(id) on delete cascade,
  order_id uuid not null unique references app.orders(id) on delete cascade,
  customer_id uuid not null references app.users(id) on delete cascade,
  discount_amount numeric(10,2) not null,
  redeemed_at timestamptz not null default now()
);
create index if not exists idx_coupon_redemptions_customer
  on app.coupon_redemptions(coupon_id, customer_id);
create table if not exists app.refunds (
  id uuid primary key default gen_random_uuid(),
  order_id uuid not null references app.orders(id) on delete cascade,
  amount numeric(10,2) not null check (amount > 0),
  reason text,
  status app.refund_status not null default 'pending',
  original_method app.payment_method,
  transaction_reference text,
  requested_by uuid references app.users(id) on delete set null,
  processed_by uuid references app.users(id) on delete set null,
  requested_at timestamptz not null default now(),
  processed_at timestamptz
);
create index if not exists idx_refunds_order on app.refunds(order_id);
create index if not exists idx_refunds_status on app.refunds(status, requested_at desc);
drop trigger if exists trg_coupons_updated_at on app.coupons;
create trigger trg_coupons_updated_at before update on app.coupons
for each row execute function app.set_updated_at();

-- From supabase/migrations/202605130001_email_verification.sql
alter table app.users
  add column if not exists email_verified boolean not null default false;
do $$ begin
  create type app.auth_code_purpose as enum ('email_verification','password_reset');
exception when duplicate_object then null; end $$;
create table if not exists app.auth_codes (
  id                 uuid primary key default gen_random_uuid(),
  user_id            uuid not null references app.users(id) on delete cascade,
  purpose            app.auth_code_purpose not null,
  code_hash          text not null,
  expires_at         timestamptz not null,
  consumed_at        timestamptz,
  attempts           int not null default 0,
  created_at         timestamptz not null default now()
);
create index if not exists auth_codes_user_purpose_idx
  on app.auth_codes (user_id, purpose, consumed_at);
create index if not exists auth_codes_expires_idx
  on app.auth_codes (expires_at);

-- From supabase/migrations/202605130002_evidence_and_broadcasts.sql
alter table app.order_assignments
  add column if not exists photo_urls text;

-- What today's code uses, but today's SQL files do not have
alter type payment_type add value if not exists 'bkash_merchant';
alter type payment_type add value if not exists 'nagad_merchant';
alter type payment_type add value if not exists 'rocket_merchant';
alter type payment_type add value if not exists 'card';
alter table payments add column if not exists payment_reference text, add column if not exists payer_phone text,
  add column if not exists applied_to_balance boolean not null default true;
create table delivery_locations (
  id uuid primary key default gen_random_uuid(), delivery_man_id uuid not null unique references users(id), order_id uuid references orders(id),
  latitude numeric(10,7) not null, longitude numeric(10,7) not null, accuracy numeric(8,2), updated_at timestamptz not null default now());
create table notification_preferences (
  id uuid primary key default gen_random_uuid(), user_id uuid not null references users(id), channel varchar(32) not null,
  notification_type varchar(64) not null default 'all', enabled boolean not null default true,
  created_at timestamptz not null default now(), updated_at timestamptz not null default now(), unique (user_id, channel, notification_type));
create table payment_audit_events (
  id uuid primary key default gen_random_uuid(), payment_id uuid references payments(id), order_id uuid not null references orders(id),
  actor_id uuid references users(id), actor_type varchar(32) not null, action varchar(80) not null,
  previous_payment_status payment_status, new_payment_status payment_status, previous_paid_amount numeric(10,2), new_paid_amount numeric(10,2),
  notes text, metadata text, created_at timestamptz not null default now());
create table payment_webhook_events (
  id uuid primary key default gen_random_uuid(), provider varchar(32) not null, event_id varchar(160), idempotency_key varchar(200) not null unique,
  payload_sha256 varchar(64) not null, signature_header text, request_headers text, raw_payload text not null, status varchar(32) not null,
  payment_id uuid references payments(id), order_id uuid references orders(id), attempt_count integer not null default 0, last_error text,
  next_retry_at timestamptz, processed_at timestamptz, created_at timestamptz not null default now(), updated_at timestamptz not null default now());

grant delete on addresses, auth_codes to ironman_app;
