-- V22__visits_without_a_man.sql: a visit of today that nobody has stands in the list of problems, see docs/CRITICS_ROUND_2.md

set search_path to app;

-- The view of V14. Only the last part is new. A visit that is late or at risk stands in the list already.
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
select 'found_not_told', p.order_id, f.piece_id, o.customer_id, f.since from findings_to_tell f join pieces p on p.id = f.piece_id join orders o on o.id = p.order_id
union all   -- it is for today, and no delivery man has it
select 'nobody_has_it', s.order_id, null, null, greatest(s.updated_at, s.day::timestamp at time zone 'Asia/Dhaka')
from stops s join orders o on o.id = s.order_id join time_windows w on w.id = s.window_id
where s.state = 'open' and s.day = (now() at time zone 'Asia/Dhaka')::date and late_since(s.kind, o.status, s.day, w.starts_at, w.ends_at) >= now();
