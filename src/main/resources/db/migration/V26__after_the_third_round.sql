-- V26__after_the_third_round.sql: what the critics found in round 3. The copy of an order by phone, a coupon in both languages, and problems that say more.
set search_path to app;

-- How a customer without the app gets the copy of an order that the office booked in a call. The office chooses it.
alter table shop_settings add column phone_order_copy text not null default 'sms' check (phone_order_copy in ('sms', 'email', 'none'));

-- The words that the customer reads beside the code. Empty: the English ones.
alter table coupons add column description_bn text;

-- The view of V23. New: a count that the office has changed before the bag was opened is what the shop's count is compared with.
create or replace view order_problems as
select 'late' as kind, o.id as order_id, null::uuid as piece_id,
  coalesce(case when s.kind = 'pickup' or o.status in ('delivery_planned', 'out_for_delivery') then s.delivery_man_id end,
    (select updated_by from order_tracking where order_id = o.id and updated_by is not null order by "timestamp" desc limit 1)) as person_id, l.since
from stops s join orders o on o.id = s.order_id join time_windows w on w.id = s.window_id
cross join lateral (select late_since(s.kind, o.status, s.day, w.starts_at, w.ends_at, o.same_day) as since) l
where s.state in ('open', 'planned', 'on_the_way', 'arrived') and l.since < now()
union all
select s.state, s.order_id, null, s.delivery_man_id, s.finished_at from stops s join orders o on o.id = s.order_id
where s.state in ('nobody_home', 'not_paid') and o.status not in ('delivered', 'closed', 'cancelled')
  and not exists (select 1 from stops n where n.order_id = s.order_id and n.kind = s.kind and n.trip_number > s.trip_number)
union all
select 'counts_differ', shop.order_id, null, shop.counted_by, shop.counted_at
from orders o join counts shop on shop.order_id = o.id and shop.kind = 'shop' and shop.struck_at is null
join lateral (select id from counts where order_id = o.id and kind in ('door', 'office') and struck_at is null and counted_at < shop.counted_at order by counted_at desc limit 1) door on true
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

-- The view of V23. New: the amount of an envelope, clothes with somebody whose account is switched off.
create or replace view problems as
select *, null::numeric as amount from order_problems
union all
select 'stain_without_answer', p.order_id, q.piece_id, q.asked_by, q.asked_at, null from piece_questions q join pieces p on p.id = q.piece_id where q.answer is null
union all
select 'claim', order_id, piece_id, coalesce(proposed_by, reported_by), created_at, null from order_issues where status in ('open', 'in_review')
union all   -- decided, but not paid yet
select 'compensation_to_pay', i.order_id, i.piece_id, o.customer_id, i.resolved_at, null from order_issues i join orders o on o.id = i.order_id
where i.status = 'resolved' and i.solution = 'money' and i.withdrawn_at is null
  and i.decided_amount > coalesce((select sum(amount) from refunds where issue_id = i.id and status = 'processed'), 0)
union all
select 'cash_difference', null, null, delivery_man_id, coalesce(counted_at, closed_at), coalesce(counted_amount, amount) - expected_amount from cash_envelopes
where coalesce(counted_amount, amount) <> expected_amount and explanation is null
union all   -- waits for the owner
select 'cut_to_decide', p.order_id, c.piece_id, c.worker_id, c.answered_at, null from pay_cuts c left join pieces p on p.id = c.piece_id where c.answered_at is not null and c.decision is null
union all   -- somebody has to call the customer
select 'found_not_told', p.order_id, f.piece_id, o.customer_id, f.since, null from findings_to_tell f join pieces p on p.id = f.piece_id join orders o on o.id = p.order_id
union all   -- it is for today, and no delivery man has it
select 'nobody_has_it', s.order_id, null, null, greatest(s.updated_at, s.day::timestamp at time zone 'Asia/Dhaka'), null
from stops s join orders o on o.id = s.order_id join time_windows w on w.id = s.window_id
where s.state = 'open' and s.day = (now() at time zone 'Asia/Dhaka')::date and late_since(s.kind, o.status, s.day, w.starts_at, w.ends_at, o.same_day) >= now()
union all   -- a bag or a parcel is with somebody who does not work here any more
select 'with_who_left', w.order_id, null, w.person_id, max(u.updated_at), null from piece_places w join users u on u.id = w.person_id
where w.place in ('with_delivery_man_to_shop', 'with_delivery_man_back') and not u.is_active group by w.order_id, w.person_id;


-- Is a coat with its trousers one suit or two? Now the name says it, at the booking, at the door and in the shop. Not if the office has given it another name.
update clothing_types set name = 'Suit (coat and trousers)', name_bn = 'স্যুট (কোট ও প্যান্ট)' where name = 'Suit' and name_bn = 'স্যুট';


-- ── Round 4: an envelope that was counted wrong, and cash that is too much ───────────────────────────────────────────

-- One digit too many while counting. It is put right once, with a reason, and the first number stays in the row.
alter table cash_envelopes
  add column first_counted    numeric(10,2),
  add column recounted_by     uuid references users(id),
  add column recounted_at     timestamptz,
  add column recounted_reason text check (btrim(recounted_reason) <> ''),
  add constraint recount_is_complete check (num_nonnulls(first_counted, recounted_by, recounted_at, recounted_reason) in (0, 4));

-- The function of V2. New: "watched" names a column that another trigger looks after.
create or replace function guard_rows() returns trigger language plpgsql set search_path = app, pg_temp as $$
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
    if how = 'watched' or (how = 'once' and o ->> col is null) or (how = 'clear' and coalesce(n ->> col, '-') in ('-', '[]')) then
      o := o - col;
      n := n - col;
    end if;
  end loop;
  if o is distinct from n then
    perform refuse('history_stays', format('This entry of %s cannot be changed any more', tg_table_name));
  end if;
  return new;
end $$;

drop trigger guard_rows on cash_envelopes;
call keep_history('cash_envelopes', 'watched:counted_amount', 'once:counted_by', 'once:counted_at',
  'once:explanation', 'once:explained_by', 'once:explained_at', 'once:answer', 'once:answered_at',
  'once:first_counted', 'once:recounted_by', 'once:recounted_at', 'once:recounted_reason');

create function check_recount() returns trigger language plpgsql set search_path = app, pg_temp as $$
begin
  if old.counted_amount is null or new.counted_amount is not distinct from old.counted_amount then return new; end if;
  if old.recounted_at is not null or new.first_counted is distinct from old.counted_amount then
    perform refuse('history_stays', 'A count is put right only once, and the first number stays');
  elsif old.explanation is not null or exists (select 1 from cash_envelopes where delivery_man_id = old.delivery_man_id and closed_at > old.closed_at)
     or exists (select 1 from shop_days where day = old.business_day and books_closed_at is not null) then
    perform refuse('count_is_used', 'Something was built on this count already');
  end if;
  return new;
end $$;
create trigger check_recount before update of counted_amount on cash_envelopes for each row execute function check_recount();

-- Too much in an envelope, and nobody knows why. It came from nowhere, so no page says any more that the owner has put it in.
alter table money_transfers drop constraint known_ways,
  add constraint known_ways check ((from_place, to_place) in (('owner', 'shop_cash'), ('shop_cash', 'owner'), ('owner', 'bkash'),
    ('bkash', 'owner'), ('bkash', 'shop_cash'), ('shop_cash', 'bkash'), ('shop_cash', 'delivery_man'),
    ('surplus', 'delivery_man'), ('owner', 'delivery_man')));   -- the last one only in old rows

alter table change_log
  drop constraint change_log_subject_check,
  add constraint change_log_subject_check check (subject in ('account', 'order', 'piece', 'stop', 'day', 'service', 'cloth_type',
    'window', 'area', 'coupon', 'claim', 'role', 'list', 'identity', 'envelope'));

-- The view of V25. New: whose envelope was put right, the number of bKash of a refund, and no "before" for a claim: that was only the limit.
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
    when 'envelope' then (select u.full_name || ', ' || e.business_day from cash_envelopes e join users u on u.id = e.delivery_man_id where e.id = c.subject_id::uuid)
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
select requested_at, requested_by, 'refund', null, kind, order_id, null, amount::text, reason || coalesce(', TrxID ' || transaction_reference, '') from refunds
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
select counted_at, counted_by, 'envelope counted', (select u.full_name from users u where u.id = delivery_man_id) || ', ' || business_day, 'counted', null, expected_amount::text, coalesce(first_counted, counted_amount)::text, explanation from cash_envelopes where counted_at is not null
union all
select books_closed_at, books_closed_by, 'day closed', day::text, 'closed', null, null, null, closing_note from shop_days where books_closed_at is not null
union all
select resolved_at, resolved_by, 'claim', null, solution, order_id, null, decided_amount::text, resolution_notes from order_issues where resolved_at is not null
union all
select withdrawn_at, withdrawn_by, 'claim withdrawn', null, solution, order_id, decided_amount::text, null, withdrawn_reason from order_issues where withdrawn_at is not null
union all
select decided_at, decided_by, 'cut from pay', (select u.full_name from users u where u.id = worker_id), decision, null, loss_amount::text, cut_amount::text, decision_text from pay_cuts where decided_at is not null
union all
select changed_at, changed_by, 'text', key, case when english is null and bangla is null and is_shown then 'standard' when is_shown then 'text' else 'hidden' end, null, null, null, reason from shop_texts;


-- ── Round 5: a mark or a photo on the wrong piece ───────────────────────────────────────────────────────────────────

-- Whoever made it takes it back within a short time. The row stays, so nobody can make proof disappear without a trace.
alter table piece_conditions add column struck_at timestamptz, add column struck_by uuid references users(id), add check ((struck_at is null) = (struck_by is null));
alter table photos add column struck_at timestamptz, add column struck_by uuid references users(id), add check ((struck_at is null) = (struck_by is null));
drop trigger guard_rows on piece_conditions;
call keep_history('piece_conditions', 'once:struck_at', 'once:struck_by');
drop trigger guard_rows on photos;
call keep_history('photos', 'once:struck_at', 'once:struck_by');

create or replace view findings_to_tell as
select f.piece_id, min(f.saved_at) as since from (
  select piece_id, saved_at from piece_conditions where found_in_work and (cardinality(marks) > 0 or note is not null) and struck_at is null
  union all
  select piece_id, saved_at from photos where purpose = 'found' and struck_at is null
) f
where f.saved_at > coalesce((select max(d.decided_at) from finding_decisions d where d.piece_id = f.piece_id), '-infinity')
group by f.piece_id;
