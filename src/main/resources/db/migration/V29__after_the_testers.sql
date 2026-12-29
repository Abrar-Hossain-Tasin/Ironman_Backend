-- What the testers of 29 December 2026 missed: a message leads to the single piece, and the office can ask a customer about a report.

-- Which single piece a message is about. Empty: the whole order, or a message from before.
alter table notifications add column piece_id uuid references pieces(id);

-- One row: a question of the office about a report, and what the customer says. The next one can only be asked after the answer.
create table issue_questions (
  id           uuid primary key default gen_random_uuid(),
  issue_id     uuid not null references order_issues(id),
  question     text not null check (btrim(question) <> ''),
  asked_by     uuid not null references users(id),
  asked_at     timestamptz not null default now(),
  answer       text check (btrim(answer) <> ''),
  answered_by  uuid references users(id),                       -- the customer, or the office after a call
  answered_at  timestamptz,
  constraint answer_has_a_name check (num_nonnulls(answer, answered_by, answered_at) in (0, 3))
);
create index issue_questions_issue on issue_questions(issue_id, asked_at);
create unique index one_open_question_of_a_report on issue_questions(issue_id) where answer is null;
call keep_history('issue_questions', 'once:answer', 'once:answered_by', 'once:answered_at');
