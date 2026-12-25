-- V11__claims_and_problems.sql: claims, lost pieces, cuts from pay, the whole list of problems. Part 6

-- There is only test data before the opening, so today's form of a report goes, and the final form is made new.
set search_path to app;
drop table order_issues cascade;

-- Cancelled after the pickup: the shop writes down how far each piece is, the customer sees the cost and says yes.
alter table orders add column stop_counted_at timestamptz, add column stop_counted_by uuid references users(id),
  add column pay_later_question text,                             -- why somebody asks the owner
  add constraint stop_count_has_a_name check ((stop_counted_at is null) = (stop_counted_by is null)),
  add constraint stopped_is_counted_first check (stop_agreed_at is null or stop_counted_at is not null);
alter table pieces add column done_when_stopped text check (done_when_stopped in ('finished', 'washed', 'nothing'));

-- What the customer taps in bKash: "Send Money" to a personal number, or "Payment" to the number of a shop. Empty: not said yet.
alter table shop_settings add column bkash_kind text check (bkash_kind in ('send_money', 'payment'));

-- One row: a report about an order, or a piece that counts as lost.
create table order_issues (
  id                 uuid primary key default gen_random_uuid(),
  order_id           uuid not null references orders(id),
  piece_id           uuid,
  issue_type         text not null check (issue_type in ('damage', 'missing', 'wrong_item', 'late', 'other')),
  description        text not null,
  reported_by        uuid references users(id),                  -- empty: the system, for a piece missing for 48 hours
  created_at         timestamptz not null default now(),
  answer_due_at      timestamptz not null,
  status             text not null default 'open' check (status in ('open', 'in_review', 'resolved', 'rejected')),
  customer_price     numeric(10,2) check (customer_price > 0),   -- what the customer paid for the piece once
  piece_age_months   integer check (piece_age_months >= 0),
  limit_amount       numeric(10,2),                              -- 10 times the price of this piece on the order
  proposed_solution  text check (proposed_solution in ('repair', 'replacement', 'exchange', 'money', 'nothing')),
  proposed_amount    numeric(10,2) check (proposed_amount >= 0),
  proposed_by        uuid references users(id),
  proposed_at        timestamptz,
  solution           text check (solution in ('repair', 'replacement', 'exchange', 'money', 'nothing')),
  decided_amount     numeric(10,2) check (decided_amount >= 0),
  resolution_notes   text,                                       -- the written answer to the customer
  resolved_by        uuid references users(id),                  -- the owner
  resolved_at        timestamptz,
  withdrawn_at       timestamptz,                                -- the piece turned up after the decision, and nothing was paid yet
  withdrawn_by       uuid references users(id),
  withdrawn_reason   text,
  version            integer not null default 0,
  foreign key (piece_id, order_id) references pieces(id, order_id),
  constraint withdrawn_has_a_reason check (num_nonnulls(withdrawn_at, withdrawn_by, withdrawn_reason) in (0, 3) and (withdrawn_at is null or status in ('resolved', 'rejected'))),
  constraint proposal_has_a_name check (num_nonnulls(proposed_solution, proposed_by, proposed_at) in (0, 3)),
  constraint answer_is_written check (case when status in ('resolved', 'rejected')
    then num_nonnulls(solution, resolution_notes, resolved_by, resolved_at) = 4 else num_nonnulls(solution, resolved_by, resolved_at) = 0 end),
  constraint money_only_for_a_piece check (coalesce(decided_amount, 0) = 0 or (coalesce(solution, '') = 'money' and piece_id is not null)),
  constraint claim_limit check (decided_amount <= limit_amount and proposed_amount <= limit_amount)
);
create index order_issues_order on order_issues(order_id);
create index order_issues_open on order_issues(answer_due_at) where status in ('open', 'in_review');
create unique index one_open_claim on order_issues(piece_id) where status in ('open', 'in_review');
call keep_rows('order_issues', 'id', 'order_id', 'piece_id', 'issue_type', 'description', 'reported_by', 'created_at');
alter table photos add foreign key (issue_id) references order_issues(id);
alter table refunds add foreign key (issue_id) references order_issues(id);

-- The limit is the rule of the order. A decided claim stays as it is, but it can be withdrawn once, as long as no money went out.
create function check_claim() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare wanted numeric; free constant text[] := array['withdrawn_at', 'withdrawn_by', 'withdrawn_reason', 'version'];
begin
  if tg_op = 'UPDATE' and old.status in ('resolved', 'rejected') then
    if old.withdrawn_at is not null or new.withdrawn_at is null or (to_jsonb(old) - free) is distinct from (to_jsonb(new) - free) then
      perform refuse('history_stays', 'A decided claim cannot be changed');
    elsif exists (select 1 from refunds where issue_id = new.id and status <> 'failed') then
      perform refuse('paid_claim_stays', 'The money is already paid, or on its way');
    end if;
    return new;
  end if;
  if new.piece_id is not null then
    select s.loss_factor * i.unit_price into wanted from pieces p join order_items i on i.id = p.order_item_id
      join orders o on o.id = p.order_id join shop_settings s on s.version = o.settings_version where p.id = new.piece_id;
  end if;
  if new.limit_amount is distinct from wanted then
    perform refuse('claim_limit_is_the_rule', format('The limit is %s, not %s', wanted, new.limit_amount));
  end if;
  return new;
end $$;
create trigger check_claim before insert or update on order_issues for each row execute function check_claim();

-- A compensation is never more than the owner decided.
create function check_compensation() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare decided numeric; paid numeric;
begin
  if new.status = 'failed' then return new; end if;
  select decided_amount into decided from order_issues where id = new.issue_id and status = 'resolved' and solution = 'money' and withdrawn_at is null for no key update;
  select coalesce(sum(amount), 0) into paid from refunds where issue_id = new.issue_id and status <> 'failed' and id <> new.id;
  if decided is null or paid + new.amount > decided then
    perform refuse('compensation_is_the_decision', format('Decided %s, already paid %s, asked %s', coalesce(decided, 0), paid, new.amount));
  end if;
  return new;
end $$;
create trigger check_compensation before insert or update on refunds for each row when (new.kind = 'compensation') execute function check_compensation();

-- One row: the owner thinks about a cut from somebody's pay. The worker sees the record and answers first.
create table pay_cuts (
  id                  uuid primary key default gen_random_uuid(),
  worker_id           uuid not null references users(id),
  piece_id            uuid references pieces(id),
  envelope_id         uuid references cash_envelopes(id),
  loss_amount         numeric(10,2) not null check (loss_amount > 0),
  record              text not null check (btrim(record) <> ''),
  opened_by           uuid not null references users(id),
  shown_at            timestamptz not null default now(),
  worker_answer       text,
  answered_at         timestamptz,
  decision            text check (decision in ('no_cut', 'cut')),
  cut_amount          numeric(10,2) not null default 0,
  decision_text       text,
  decided_by          uuid references users(id),
  decided_at          timestamptz,
  constraint one_piece_or_one_day check (num_nonnulls(piece_id, envelope_id) = 1),
  constraint worker_answers_first check (decision is null or answered_at is not null),
  constraint decision_is_written check (num_nonnulls(decision, decision_text, decided_by, decided_at) in (0, 4)),
  constraint cut_not_above_loss check (case when decision = 'cut' then cut_amount > 0 and cut_amount <= loss_amount else cut_amount = 0 end)
);
create index pay_cuts_worker on pay_cuts(worker_id);
create index pay_cuts_open on pay_cuts(shown_at) where decision is null;
call keep_rows('pay_cuts', 'id', 'worker_id', 'piece_id', 'envelope_id', 'loss_amount', 'record', 'opened_by', 'shown_at');

-- Everything that needs somebody, with a name beside it.
create view problems as
select * from order_problems
union all
select 'stain_without_answer', p.order_id, q.piece_id, q.asked_by, q.asked_at from piece_questions q join pieces p on p.id = q.piece_id where q.answer is null
union all
select 'claim', order_id, piece_id, coalesce(proposed_by, reported_by), created_at from order_issues where status in ('open', 'in_review')
union all   -- decided, but not paid yet
select 'compensation_to_pay', i.order_id, i.piece_id, o.customer_id, i.resolved_at from order_issues i join orders o on o.id = i.order_id
where i.status = 'resolved' and i.solution = 'money' and i.withdrawn_at is null
  and i.decided_amount > coalesce((select sum(amount) from refunds where issue_id = i.id and status = 'processed'), 0)
union all
select 'cash_difference', null, null, delivery_man_id, coalesce(counted_at, closed_at) from cash_envelopes
where coalesce(counted_amount, amount) <> expected_amount and explanation is null
union all   -- waits for the owner
select 'cut_to_decide', p.order_id, c.piece_id, c.worker_id, c.answered_at from pay_cuts c left join pieces p on p.id = c.piece_id where c.answered_at is not null and c.decision is null;

-- Today's word lists. The last table that used them is gone.
drop type assignment_status, assignment_type, auth_code_purpose, cod_confirmation_status, discount_type, issue_status, issue_type, order_status, payment_method, payment_status, payment_type, refund_status, user_role;
