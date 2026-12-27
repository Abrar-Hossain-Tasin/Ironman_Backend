-- V25__more_from_the_office.sql: the owner's wish of 2026-12-27. What stood fixed in the code can be changed in the office: services, times,
-- some rules in hours and days, two lists, the name and the look of the shop, the texts of the website, the policies and the messages to customers.

set search_path to app;

-- ── Services ─────────────────────────────────────────────────────────────────

-- The office adds services. The steps (part, needs_cleaning, needs_ironing) stay as they were at the beginning, because orders in work go by them.
alter table service_categories add column icon text not null default 'steam'
  check (icon in ('wash', 'wash_iron', 'iron', 'dry_clean', 'steam', 'home', 'shoe', 'bag', 'star'));
update service_categories set icon = code where code in ('wash', 'wash_iron', 'iron', 'dry_clean', 'steam');
call keep_rows('service_categories', 'code', 'part', 'needs_cleaning', 'needs_ironing');

-- time_windows: other hours are a new row, and the old one is switched off. So a visit that is booked keeps its time.

-- ── Rules in hours, minutes and days ─────────────────────────────────────────

alter table shop_settings
  add column answer_hours       integer not null default 48 check (answer_hours between 1 and 720),       -- a report gets its written answer within
  add column search_hours       integer not null default 48 check (search_hours between 1 and 720),       -- a missing piece counts as lost after
  add column door_wait_minutes  integer not null default 5  check (door_wait_minutes between 1 and 60),   -- a delivery man waits so long at a door
  add column refund_days        integer not null default 5  check (refund_days between 1 and 60);         -- working days until money is back

-- ── Lists ────────────────────────────────────────────────────────────────────

-- One row: a kind of expense, or something that can be seen on a piece of clothing.
create table list_words (
  list           text not null check (list in ('expense', 'mark')),
  code           text not null check (code ~ '^[a-z0-9_]{1,60}$'),
  name           text not null check (btrim(name) <> ''),
  name_bn        text not null check (btrim(name_bn) <> ''),
  is_fixed       boolean not null default false,             -- the system itself uses it, so it cannot be switched off
  is_active      boolean not null default true,
  display_order  integer not null default 0,
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  primary key (list, code)
);
create unique index list_words_name on list_words(list, lower(name));
create unique index list_words_name_bn on list_words(list, name_bn);
create trigger set_updated_at before update on list_words for each row execute function set_updated_at();
call keep_rows('list_words', 'list', 'code', 'is_fixed');
insert into list_words (list, code, name, name_bn, is_fixed, display_order) values
  ('expense', 'supplies',         'Soap, bags, hangers', 'সাবান, ব্যাগ, হ্যাঙ্গার', false, 1),
  ('expense', 'petrol_and_calls', 'Petrol and calls', 'তেল ও ফোন খরচ', false, 2),
  ('expense', 'wage',             'Wage', 'বেতন', true,  3),
  ('expense', 'overtime',         'Overtime', 'ওভারটাইম', false, 4),
  ('expense', 'repair',           'Repair', 'মেরামত', false, 5),
  ('expense', 'shortage',         'Missing cash', 'কম পড়া টাকা', true,  6),
  ('expense', 'other',            'Something else', 'অন্য কিছু', true,  7),
  ('mark',    'old_stain',        'Old stain', 'পুরোনো দাগ', false, 1),
  ('mark',    'burn',             'Burn mark', 'পোড়া দাগ', false, 2),
  ('mark',    'hole',             'Hole', 'ফুটো', false, 3),
  ('mark',    'missing_button',   'Button missing', 'বোতাম নেই', false, 4),
  ('mark',    'tear',             'Tear', 'ছেঁড়া', false, 5),
  ('mark',    'faded',            'Faded', 'রং উঠে গেছে', false, 6),
  ('mark',    'other',            'Something else', 'অন্য কিছু', true,  7);

-- The words of a list can grow, so the list itself says what is right, and no fixed check any more.
create function word_is_in_list() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare value jsonb := to_jsonb(new) -> tg_argv[1]; word text;
begin
  for word in select jsonb_array_elements_text(case jsonb_typeof(value) when 'array' then value else jsonb_build_array(value) end) loop
    if not exists (select 1 from list_words w where w.list = tg_argv[0] and w.code = word) then
      perform refuse('not_in_the_list', format('%s is not in the list %s', word, tg_argv[0]));
    end if;
  end loop;
  return new;
end $$;
alter table expenses drop constraint expenses_kind_check;
create trigger kind_is_in_list before insert on expenses for each row execute function word_is_in_list('expense', 'kind');
alter table piece_conditions drop constraint piece_conditions_marks_check;
create trigger marks_are_in_list before insert on piece_conditions for each row execute function word_is_in_list('mark', 'marks');

-- ── Name and look of the shop ────────────────────────────────────────────────

-- One row: a logo. Everybody may see it, and it never changes: a new one is a new row.
create table shop_logos (
  id         uuid primary key default gen_random_uuid(),
  png        bytea not null,
  width      integer not null check (width > 0),
  height     integer not null check (height > 0),
  is_clear   boolean not null,                               -- one can see through its background, so it can be shown in white on a dark one
  added_by   uuid not null references users(id),
  added_at   timestamptz not null default now()
);
call keep_history('shop_logos');

-- Only one row. What is empty is shown as the system brings it.
create table shop_identity (
  id            integer primary key default 1 check (id = 1),
  name          text check (btrim(name) <> ''),
  name_bn       text check (btrim(name_bn) <> ''),
  tagline       text check (btrim(tagline) <> ''),
  tagline_bn    text check (btrim(tagline_bn) <> ''),
  address       text check (btrim(address) <> ''),
  address_bn    text check (btrim(address_bn) <> ''),
  city          text check (btrim(city) <> ''),              -- stands in a new address, and helps to find a street on the map
  city_bn       text check (btrim(city_bn) <> ''),
  main_color    text check (main_color ~ '^#[0-9a-f]{6}$'),  -- the dark one, for large areas
  accent_color  text check (accent_color ~ '^#[0-9a-f]{6}$'),
  logo_id       uuid references shop_logos(id),
  updated_at    timestamptz not null default now(),
  version       integer not null default 0
);
create trigger set_updated_at before update on shop_identity for each row execute function set_updated_at();
call keep_rows('shop_identity', 'id');
insert into shop_identity default values;

-- ── Texts ────────────────────────────────────────────────────────────────────

-- One row: how the office has written a text from a moment on. The newest one of a key counts. Both empty: again as the system brings it.
-- The keys: 'site.…' a text of the website, 'policy.…' one of the three policies, 'message.' and then the English sentence of the system.
create table shop_texts (
  id          bigint generated always as identity primary key,
  key         text not null check (btrim(key) <> ''),
  english     text,
  bangla      text,
  is_shown    boolean not null default true,                 -- off: the page leaves it out
  changed_at  timestamptz not null default now(),
  changed_by  uuid not null references users(id),
  reason      text not null check (btrim(reason) <> '')
);
create index shop_texts_key on shop_texts(key, id desc);
call keep_history('shop_texts');

-- ── History ──────────────────────────────────────────────────────────────────

alter table change_log
  drop constraint change_log_subject_check,
  add constraint change_log_subject_check check (subject in ('account', 'order', 'piece', 'stop', 'day', 'service', 'cloth_type',
    'window', 'area', 'coupon', 'claim', 'role', 'list', 'identity'));

-- The view of V24. New are the words of the lists and the texts.
create or replace view all_changes as
select c.changed_at, c.changed_by, c.subject,
  case c.subject
    when 'account' then (select u.full_name from users u where u.id = c.subject_id::uuid)
    when 'service' then (select s.name from service_categories s where s.id = c.subject_id::uuid)
    when 'cloth_type' then (select t.name from clothing_types t where t.id = c.subject_id::uuid)
    when 'area' then (select a.name from areas a where a.id = c.subject_id::uuid)
    when 'coupon' then (select k.code from coupons k where k.id = c.subject_id::uuid)
    when 'role' then (select coalesce(r.name, r.standard) from work_roles r where r.id = c.subject_id::uuid)
    when 'list' then (select l.name from list_words l where l.list || '/' || l.code = c.subject_id)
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
select struck_at, struck_by, 'refund struck out', null, kind, order_id, amount::text, null, struck_reason from refunds where struck_at is not null
union all
select given_at, given_by, 'credit', null, 'given', from_order_id, null, amount::text, reason from credits
union all
select struck_at, struck_by, 'credit struck out', null, 'given', from_order_id, amount::text, null, struck_reason from credits where struck_at is not null
union all
select paid_at, paid_by, 'expense', taken_by_name, kind, null, null, amount::text, description from expenses
union all
select struck_at, struck_by, 'expense struck out', taken_by_name, kind, null, amount::text, null, struck_reason from expenses where struck_at is not null
union all
select made_at, made_by, 'transfer', null, from_place || ' to ' || to_place, null, null, amount::text, reason from money_transfers
union all
select verified_at, verified_by, 'payment checked', null, case when bkash_found then 'number found' when bkash_found is false then 'number not found' else 'marked cash is right' end, order_id, null, amount::text, coalesce(payment_reference, to_check)
from payments where verified_at is not null
union all
select settled_at, settled_by, 'phone entry settled', null, action, order_id, null, null, settled_note from client_actions where settled_at is not null
union all
select counted_at, counted_by, 'envelope counted', (select u.full_name from users u where u.id = delivery_man_id) || ', ' || business_day, 'counted', null, expected_amount::text, counted_amount::text, explanation from cash_envelopes where counted_at is not null
union all
select books_closed_at, books_closed_by, 'day closed', day::text, 'closed', null, null, null, closing_note from shop_days where books_closed_at is not null
union all
select resolved_at, resolved_by, 'claim', null, solution, order_id, limit_amount::text, decided_amount::text, resolution_notes from order_issues where resolved_at is not null
union all
select withdrawn_at, withdrawn_by, 'claim withdrawn', null, solution, order_id, decided_amount::text, null, withdrawn_reason from order_issues where withdrawn_at is not null
union all
select decided_at, decided_by, 'cut from pay', (select u.full_name from users u where u.id = worker_id), decision, null, loss_amount::text, cut_amount::text, decision_text from pay_cuts where decided_at is not null
union all
select changed_at, changed_by, 'text', key, case when english is null and bangla is null and is_shown then 'standard' when is_shown then 'text' else 'hidden' end, null, null, null, reason from shop_texts;
