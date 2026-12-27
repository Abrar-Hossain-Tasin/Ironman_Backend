-- V24__roles_with_chosen_work.sql: the owner's wish of 2026-12-27. The owner makes roles, ticks what each of them may do, and gives a person several of them.

set search_path to app;

-- One row: a role that a person in the shop can have. Eight of them come with the system, the others are made by the owner.
-- What the owner of the shop and a customer may do stands in the code (Right) and is never changed here.
create table work_roles (
  id           uuid primary key default gen_random_uuid(),
  standard     text unique check (standard in ('delivery_man', 'shift_lead', 'stain_expert', 'ironer', 'packer', 'washer', 'operations_admin', 'accounts_admin')),
  name         text check (btrim(name) <> ''),               -- typed by the owner. The eight have their name in both languages on the pages
  rights       text[],                                       -- what is ticked, names of Right. Empty: as the system brings it
  is_active    boolean not null default true,                -- off: nobody can get it any more
  created_by   uuid references users(id),
  created_at   timestamptz not null default now(),
  updated_at   timestamptz not null default now(),
  version      integer not null default 0,
  constraint role_has_one_name check ((standard is null) <> (name is null)),
  constraint own_role_says_what check (standard is not null or cardinality(rights) > 0)
);
create unique index work_roles_name on work_roles(lower(name));
create trigger set_updated_at before update on work_roles for each row execute function set_updated_at();
call keep_rows('work_roles', 'standard');
insert into work_roles (standard) values ('operations_admin'), ('accounts_admin'), ('shift_lead'), ('delivery_man'), ('stain_expert'), ('ironer'), ('packer'), ('washer');

-- One row: one more role of a person, beside the one in users.role. Who changed it stands in change_log.
create table user_roles (
  user_id  uuid not null references users(id),
  role_id  uuid not null references work_roles(id),
  primary key (user_id, role_id)
);
create index user_roles_role on user_roles(role_id);
grant delete on user_roles to ironman_app;

-- 'staff': works here, but has only roles that the owner made. extra_rights: work for this one person, beside the roles.
alter table users
  add column extra_rights text[] not null default '{}',
  drop constraint users_role_check,
  add constraint users_role_check check (role in ('customer', 'staff', 'delivery_man', 'shift_lead', 'stain_expert', 'ironer', 'packer', 'washer',
    'operations_admin', 'accounts_admin', 'owner')),
  add constraint customers_have_no_work check (role <> 'customer' or extra_rights = '{}');

alter table change_log
  drop constraint change_log_subject_check,
  add constraint change_log_subject_check check (subject in ('account', 'order', 'piece', 'stop', 'day', 'service', 'cloth_type',
    'window', 'area', 'coupon', 'claim', 'role'));

-- In a small shop one person can have both kinds of work: bring the clothes and take them in, bring the cash and count it.
-- The page warns the owner before, both names stand in the row, and the owner is told when somebody counts the own envelope.
alter table handovers drop constraint two_people;
alter table cash_envelopes drop constraint somebody_else_counts;

-- The view of V20. Only the name of a role is new.
create or replace view all_changes as
select c.changed_at, c.changed_by, c.subject,
  case c.subject
    when 'account' then (select u.full_name from users u where u.id = c.subject_id::uuid)
    when 'service' then (select s.name from service_categories s where s.id = c.subject_id::uuid)
    when 'cloth_type' then (select t.name from clothing_types t where t.id = c.subject_id::uuid)
    when 'area' then (select a.name from areas a where a.id = c.subject_id::uuid)
    when 'coupon' then (select k.code from coupons k where k.id = c.subject_id::uuid)
    when 'role' then (select coalesce(r.name, r.standard) from work_roles r where r.id = c.subject_id::uuid)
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
select decided_at, decided_by, 'cut from pay', (select u.full_name from users u where u.id = worker_id), decision, null, loss_amount::text, cut_amount::text, decision_text from pay_cuts where decided_at is not null;
