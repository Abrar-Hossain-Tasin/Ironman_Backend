-- V10_1__own_words_about_money.sql: what the delivery man says about a difference, and "I got my pay" or "I did not get it". Step 4.3

set search_path to app;

alter table cash_envelopes
  add column answer      text check (btrim(answer) <> ''),   -- the words of the delivery man. The explanation comes from the office
  add column answered_at timestamptz,
  add constraint answer_comes_after_the_count check (num_nonnulls(answer, answered_at) in (0, 2) and (answer is null or counted_at is not null));
drop trigger guard_rows on cash_envelopes;
call keep_history('cash_envelopes', 'once:counted_amount', 'once:counted_by', 'once:counted_at',
  'once:explanation', 'once:explained_by', 'once:explained_at', 'once:answer', 'once:answered_at');

-- "I did not get it" stays readable, also if the money comes later.
alter table expenses
  add column received_at     timestamptz,
  add column not_received_at timestamptz,
  add column not_received    text check (btrim(not_received) <> ''),
  add constraint only_wages_are_received check (kind = 'wage' or num_nonnulls(received_at, not_received_at) = 0),
  add constraint not_received_has_a_time check (num_nonnulls(not_received_at, not_received) in (0, 2));
drop trigger guard_rows on expenses;
call keep_history('expenses', 'once:struck_at', 'once:struck_by', 'once:struck_reason', 'once:struck_day',
  'once:received_at', 'once:not_received_at', 'once:not_received');
