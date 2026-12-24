-- V2__accounts.sql: helpers, people, sign-ins, codes, history, actions from phones, the bell. Step 0.4

-- There is only test data before the opening, so today's form goes, with every test row that hangs on it, and the final form is made new.
-- The price list and the coupons stay. Only the name of who set a price goes.
set search_path to app;
alter table service_pricing drop constraint service_pricing_set_by_admin_id_fkey;
update service_pricing set set_by_admin_id = null;
truncate table users, auth_codes, notifications, customer_profiles, notification_preferences cascade;
drop table users cascade;
drop table auth_codes cascade;
drop table notifications cascade;
drop table customer_profiles cascade;
drop table notification_preferences cascade;

-- The shop's day of a moment.
create function shop_day(moment timestamptz default now()) returns date
  language sql immutable parallel safe return (moment at time zone 'Asia/Dhaka')::date;

-- One way to say no. The backend reads the rule name from the error and shows its own text in Bangla or English.
create function refuse(rule text, why text) returns void language plpgsql as $$
begin
  raise exception using errcode = '23514', constraint = rule, message = why;
end $$;

create or replace function set_updated_at() returns trigger language plpgsql as $$
begin
  new.updated_at := now();
  return new;
end $$;

-- Guards a table: nobody deletes a row, not even the owner of the shop. (Tables without a guard: the backend's user has no right to delete there.)
-- With 'fixed' as first argument, the other arguments name columns that never change.
-- Without it, nothing in a row can change, except:
--   'once:column'   empty to a value, one time          'clear:column'  a value to empty or '-' (a customer's personal data)
create function guard_rows() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare
  o jsonb; n jsonb; how text; col text; i integer;
begin
  if tg_op = 'DELETE' then
    perform refuse('nobody_deletes', format('Rows of %s are never deleted', tg_table_name));
  end if;
  o := to_jsonb(old);
  n := to_jsonb(new);
  if tg_nargs > 0 and tg_argv[0] = 'fixed' then
    for i in 1 .. tg_nargs - 1 loop
      if o -> tg_argv[i] is distinct from n -> tg_argv[i] then
        perform refuse('fixed_column', format('%s.%s never changes', tg_table_name, tg_argv[i]));
      end if;
    end loop;
    return new;
  end if;
  for i in 0 .. tg_nargs - 1 loop
    how := split_part(tg_argv[i], ':', 1);
    col := split_part(tg_argv[i], ':', 2);
    if (how = 'once' and o ->> col is null) or (how = 'clear' and coalesce(n ->> col, '-') in ('-', '[]')) then
      o := o - col;
      n := n - col;
    end if;
  end loop;
  if o is distinct from n then
    perform refuse('history_stays', format('This entry of %s cannot be changed any more', tg_table_name));
  end if;
  return new;
end $$;

create procedure guard(tbl regclass, args text[]) language plpgsql set search_path = app, pg_temp as $$
begin
  execute format('create trigger guard_rows before update or delete on %s for each row execute function guard_rows(%s)',
    tbl, (select coalesce(string_agg(quote_literal(a), ', '), '') from unnest(args) a));
end $$;

-- Rows stay for ever. The named columns never change.
create procedure keep_rows(tbl regclass, variadic fixed text[]) language plpgsql set search_path = app, pg_temp as $$
begin call guard(tbl, array['fixed'] || fixed); end $$;

-- Rows stay for ever and never change, except as the arguments say.
create procedure keep_history(tbl regclass, variadic allowed text[] default '{}') language plpgsql set search_path = app, pg_temp as $$
begin call guard(tbl, allowed); end $$;

-- One row: a person who signs in, or whose name is needed (the washer has no screen).
create table users (
  id                    uuid primary key default gen_random_uuid(),
  full_name             text not null check (btrim(full_name) <> ''),
  phone                 text unique check (phone ~ '^\+8801[3-9][0-9]{8}$'),
  phone_verified        boolean not null default false,
  email                 text unique check (email = lower(email) and email like '_%@_%'),
  email_verified        boolean not null default false,
  password_hash         text,                              -- empty: washer, or a customer the office added on the phone
  role                  text not null default 'customer' check (role in ('customer', 'delivery_man', 'shift_lead',
                          'stain_expert', 'ironer', 'packer', 'washer', 'operations_admin', 'accounts_admin', 'owner')),
  language              text not null default 'bn' check (language in ('bn', 'en')),
  profile_picture_url   text,
  is_active             boolean not null default true,     -- read on every request, so switching off works at once
  created_by            uuid references users(id),
  delete_requested_at   timestamptz,                       -- the customer asked, but an order is still open
  deleted_at            timestamptz,
  created_at            timestamptz not null default now(),
  updated_at            timestamptz not null default now(),
  version               integer not null default 0,
  constraint washer_has_no_password check (role <> 'washer' or password_hash is null),
  constraint somebody_can_be_reached check (deleted_at is not null or phone is not null
    or (role <> 'customer' and (email is not null or role = 'washer'))),
  constraint deleted_is_empty check (deleted_at is null
    or (phone is null and email is null and password_hash is null and profile_picture_url is null and not is_active))
);
create trigger set_updated_at before update on users for each row execute function set_updated_at();

-- One row: one sign-in on one phone or browser. Ending the row ends the sign-in and the push messages.
create table user_sessions (
  id             uuid primary key default gen_random_uuid(),
  user_id        uuid not null references users(id),
  token_hash     text not null unique,                     -- only a hash of the long-lived token. It changes with every use
  old_token_hash text unique,                              -- the one before: valid for two more minutes, because an answer can get lost
  token_since    timestamptz not null default now(),       -- the moment of the last change
  client         text not null check (client in ('website', 'app')),
  app_version    text,                                     -- "please update"
  device         text,
  push_token     text,                                     -- address for messages in the app (Firebase)
  started_at     timestamptz not null default now(),
  last_used_at   timestamptz not null default now(),       -- the office sees when a phone was last heard from
  expires_at     timestamptz not null,
  ended_at       timestamptz,
  end_reason     text check (end_reason in ('signed_out', 'password_changed', 'switched_off', 'replaced')),
  check ((ended_at is null) = (end_reason is null))
);
create index user_sessions_open on user_sessions(user_id) where ended_at is null;
create unique index push_token_once on user_sessions(push_token) where ended_at is null and push_token is not null;

-- One row: one code sent by SMS or e-mail. A new customer has no account yet, so user_id can be empty.
-- The backend counts these rows for "one a minute, five a day for a number, so many a day for the shop". They stay for a week.
create table auth_codes (
  id             uuid primary key default gen_random_uuid(),
  purpose        text not null check (purpose in ('phone_verification', 'email_verification', 'password_reset')),
  sent_to        text not null,                            -- phone number or e-mail address
  user_id        uuid references users(id),
  code_hash      text not null,
  attempts       integer not null default 0 constraint code_five_tries check (attempts between 0 and 5),
  created_at     timestamptz not null default now(),
  expires_at     timestamptz not null,
  consumed_at    timestamptz,
  check (expires_at > created_at)
);
create index auth_codes_last on auth_codes(sent_to, purpose, created_at desc);

-- One row: somebody changed something that has no history of its own (role, account, stop, day limit, area …).
-- Never write names, phone numbers or addresses into it, only that they changed.
create table change_log (
  id             bigint generated always as identity primary key,
  changed_at     timestamptz not null default now(),
  changed_by     uuid references users(id),                -- empty: the system itself
  actor_role     text,                                     -- the role at that moment
  subject        text not null check (subject in ('account', 'order', 'piece', 'stop', 'day', 'service', 'cloth_type',
                   'window', 'area', 'coupon', 'claim')),
  subject_id     text not null,
  order_id       uuid,
  what           text not null,                            -- for example 'role' or 'piece_limit'
  old_value      text,
  new_value      text,
  reason         text not null check (btrim(reason) <> '')
);
create index change_log_subject on change_log(subject, changed_at desc);
create index change_log_order on change_log(order_id) where order_id is not null;
call keep_history('change_log');

-- One row: one action from a phone. The phone makes the id and sends it again with every retry. The row is saved together with the work.
-- If something did not fit, to_check says what. What was typed is kept, and the row stands in the list of problems until the office settled it.
create table client_actions (
  id             uuid primary key,
  user_id        uuid not null references users(id),
  action         text not null,
  order_id       uuid,
  stop_id        uuid,
  done_at        timestamptz not null,                     -- the moment of the tap, corrected if the phone's clock is wrong
  received_at    timestamptz not null default now(),
  was_done       boolean not null default true,            -- false: the step was not possible any more
  to_check       text check (to_check in ('stop_was_moved', 'not_possible', 'total_differs')),
  input          jsonb,                                    -- what was typed. Only kept if somebody has to look at it
  answer         jsonb,                                    -- a repeat gets the same answer; no personal data in it
  settled_at     timestamptz,
  settled_by     uuid references users(id),
  settled_note   text,
  constraint nothing_typed_is_lost check ((was_done or to_check is not null) and (to_check is null) = (input is null)),
  constraint settled_has_a_name check (num_nonnulls(settled_at, settled_by, settled_note) in (0, 3) and (settled_at is null or to_check is not null))
);
create index client_actions_old on client_actions(received_at);
create index client_actions_to_check on client_actions(received_at) where to_check is not null and settled_at is null;
grant delete on user_sessions, auth_codes, client_actions to ironman_app;

-- One row: one line in the bell on the website and in the app.
create table notifications (
  id            uuid primary key default gen_random_uuid(),
  user_id       uuid not null references users(id),
  title         text not null,
  body          text not null,
  type          text not null,
  reference_id  uuid,
  is_read       boolean not null default false,
  created_at    timestamptz not null default now()
);
create index notifications_user on notifications(user_id, is_read, created_at desc);
grant delete on notifications to ironman_app;

-- The new roles do not exist in the old type.
alter table order_tracking alter column actor_role type text;

-- These tables point to the new ones. Most of them are made new themselves in a later file.
alter table addresses add constraint addresses_user_id_fkey FOREIGN KEY (user_id) REFERENCES users(id) ON DELETE CASCADE;
alter table coupon_redemptions add constraint coupon_redemptions_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES users(id) ON DELETE CASCADE;
alter table delivery_locations add constraint delivery_locations_delivery_man_id_fkey FOREIGN KEY (delivery_man_id) REFERENCES users(id);
alter table order_assignments add constraint order_assignments_assigned_by_fkey FOREIGN KEY (assigned_by) REFERENCES users(id) ON DELETE SET NULL;
alter table order_assignments add constraint order_assignments_assigned_to_fkey FOREIGN KEY (assigned_to) REFERENCES users(id);
alter table order_issues add constraint order_issues_reported_by_fkey FOREIGN KEY (reported_by) REFERENCES users(id) ON DELETE RESTRICT;
alter table order_issues add constraint order_issues_resolved_by_fkey FOREIGN KEY (resolved_by) REFERENCES users(id) ON DELETE SET NULL;
alter table order_receipts add constraint order_receipts_generated_by_fkey FOREIGN KEY (generated_by) REFERENCES users(id) ON DELETE SET NULL;
alter table order_reviews add constraint order_reviews_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES users(id) ON DELETE CASCADE;
alter table order_reviews add constraint order_reviews_delivery_man_id_fkey FOREIGN KEY (delivery_man_id) REFERENCES users(id) ON DELETE SET NULL;
alter table order_tracking add constraint order_tracking_updated_by_fkey FOREIGN KEY (updated_by) REFERENCES users(id) ON DELETE SET NULL;
alter table orders add constraint orders_customer_id_fkey FOREIGN KEY (customer_id) REFERENCES users(id);
alter table payment_audit_events add constraint payment_audit_events_actor_id_fkey FOREIGN KEY (actor_id) REFERENCES users(id);
alter table payments add constraint payments_collected_by_fkey FOREIGN KEY (collected_by) REFERENCES users(id) ON DELETE SET NULL;
alter table payments add constraint payments_verified_by_fkey FOREIGN KEY (verified_by) REFERENCES users(id) ON DELETE SET NULL;
alter table refunds add constraint refunds_processed_by_fkey FOREIGN KEY (processed_by) REFERENCES users(id) ON DELETE SET NULL;
alter table refunds add constraint refunds_requested_by_fkey FOREIGN KEY (requested_by) REFERENCES users(id) ON DELETE SET NULL;
alter table service_pricing add constraint service_pricing_set_by_admin_id_fkey FOREIGN KEY (set_by_admin_id) REFERENCES users(id) ON DELETE SET NULL;

-- Nothing uses this type any more. If the extension was here before us, it stays.
do $$ begin
  if exists (select 1 from pg_extension where extname = 'citext' and extnamespace = 'app'::regnamespace) then drop extension citext; end if;
end $$;
