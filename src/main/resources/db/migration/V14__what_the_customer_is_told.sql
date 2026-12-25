-- V14__what_the_customer_is_told.sql: the owner's answers of 2026-12-25. Something found during the work is told on the phone first,
-- and then stands on the page of the customer. Cuts from a pay are switched off until the owner allows them. Part 8

set search_path to app;

-- One row: the office has dealt with everything that was found on a piece until this moment.
create table finding_decisions (
  id             uuid primary key default gen_random_uuid(),
  piece_id       uuid not null references pieces(id),
  customer_told  boolean not null,                              -- false: nothing that the customer has to know
  words          text not null check (btrim(words) <> ''),      -- told: the customer reads them. Not told: why, only for the office
  decided_by     uuid not null references users(id),
  decided_at     timestamptz not null default now()
);
create index finding_decisions_piece on finding_decisions(piece_id);
call keep_history('finding_decisions');

create index photos_found on photos(piece_id) where purpose = 'found';
create index piece_conditions_found on piece_conditions(piece_id) where found_in_work;

-- One row: a piece on which something was found, and the office has not dealt with it yet.
create view findings_to_tell as
select f.piece_id, min(f.saved_at) as since from (
  select piece_id, saved_at from piece_conditions where found_in_work and (cardinality(marks) > 0 or note is not null)
  union all
  select piece_id, saved_at from photos where purpose = 'found'
) f
where f.saved_at > coalesce((select max(d.decided_at) from finding_decisions d where d.piece_id = f.piece_id), '-infinity')
group by f.piece_id;

create or replace view problems as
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
select 'cut_to_decide', p.order_id, c.piece_id, c.worker_id, c.answered_at from pay_cuts c left join pieces p on p.id = c.piece_id where c.answered_at is not null and c.decision is null
union all   -- somebody has to call the customer
select 'found_not_told', p.order_id, f.piece_id, o.customer_id, f.since from findings_to_tell f join pieces p on p.id = f.piece_id join orders o on o.id = p.order_id;

-- Off, until a lawyer has said what the law allows
alter table shop_settings add column pay_cuts_allowed boolean not null default false;
