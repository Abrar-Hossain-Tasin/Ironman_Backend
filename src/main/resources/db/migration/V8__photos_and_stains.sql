-- V8__photos_and_stains.sql: tag numbers, photos, the condition before the work, questions to the customer. Part 3

set search_path to app;

-- The tags are washed with the clothes and used again. After the last one the first one comes again, and one that is still in use is left out.
create sequence tag_numbers as integer maxvalue 2000 cycle;
create function next_tag() returns integer language plpgsql set search_path = app, pg_temp as $$
declare tag integer;
begin
  for attempt in 1..2000 loop
    tag := nextval('tag_numbers');
    if not exists (select 1 from pieces where tag_number = tag and accepted_at is null) then return tag; end if;
  end loop;
  perform refuse('no_tag_is_free', 'All 2000 tags are in use');
end $$;

-- When the cleaning or the ironing of the part of this piece began. Empty: not yet. An order with one part has no part in its history.
create function work_began_at(piece uuid) returns timestamptz language sql stable set search_path = app, pg_temp as $$
  select min(t."timestamp") from pieces p join order_items i on i.id = p.order_item_id join order_parts op on op.id = i.part_id
  join order_tracking t on t.order_id = p.order_id and (t.part = op.kind or t.part is null) and t.status in ('cleaning', 'ironing')
  where p.id = piece
$$;

-- One row: a photo. The file lies in a private store, the backend gives it out.
create table photos (
  id            uuid primary key default gen_random_uuid(),
  order_id      uuid not null references orders(id),
  piece_id      uuid,
  issue_id      uuid,
  purpose       text not null check (purpose in ('condition', 'found', 'claim')),   -- before the work, during the work, of the customer
  storage_path  text not null unique,
  taken_by      uuid not null references users(id),
  taken_at      timestamptz not null,
  saved_at      timestamptz not null default now(),
  foreign key (piece_id, order_id) references pieces(id, order_id),
  constraint photo_belongs_somewhere check (case purpose when 'claim' then issue_id is not null else piece_id is not null end)
);
create index photos_order on photos(order_id);
create index photos_piece on photos(piece_id);
call keep_history('photos');

-- One row: what somebody saw on a piece.
create table piece_conditions (
  id            uuid primary key default gen_random_uuid(),
  piece_id      uuid not null references pieces(id),
  marks         text[] not null default '{}' check (marks <@ array['old_stain', 'hole', 'missing_button', 'tear', 'faded', 'other']),
  care          text check (care in ('low_heat', 'no_iron', 'normal')),             -- the newest one counts. 'normal' takes a wrong sign away
  note          text,
  found_in_work boolean not null default false,                                     -- no proof of how it came: the work had begun
  recorded_by   uuid not null references users(id),
  recorded_at   timestamptz not null,
  saved_at      timestamptz not null default now(),
  check (cardinality(marks) > 0 or care is not null or note is not null)
);
create index piece_conditions_piece on piece_conditions(piece_id);
call keep_history('piece_conditions');

-- One row: a question about a risky piece. Without an answer by the end of the next day it is cleaned gently.
create table piece_questions (
  id              uuid primary key default gen_random_uuid(),
  piece_id        uuid not null references pieces(id),
  question        text not null,
  asked_by        uuid not null references users(id),
  asked_at        timestamptz not null default now(),
  answer_due_at   timestamptz not null,
  answer          text check (answer in ('yes', 'no', 'no_answer')),
  answered_by     uuid references users(id),                    -- the customer, or the office after a call; empty: nobody
  answered_at     timestamptz,
  constraint answered_has_a_time check ((answer is null) = (answered_at is null)),
  constraint answer_has_a_name check (answer is null or (answer = 'no_answer') = (answered_by is null))
);
create unique index one_open_question on piece_questions(piece_id) where answer is null;
create index piece_questions_piece on piece_questions(piece_id);
create index piece_questions_due on piece_questions(answer_due_at) where answer is null;
call keep_history('piece_questions', 'once:answer', 'once:answered_by', 'once:answered_at');

-- The condition counts as proof only because it is from before the work. What counts is the moment of the photo or the tap:
-- a photo that waited on a phone may arrive later. Pages show both moments. A piece that waits for an answer lies aside while the others go on.
create function check_before_work() returns trigger language plpgsql set search_path = app, pg_temp as $$
declare seen timestamptz := (to_jsonb(new) ->> tg_argv[0])::timestamptz;
begin
  if seen > work_began_at(new.piece_id) and not exists (select 1 from pieces where id = new.piece_id and mark = 'waiting') then
    perform refuse('condition_before_work', 'The work on this piece had begun');
  end if;
  return new;
end $$;
create trigger check_before_work before insert on piece_conditions for each row when (not new.found_in_work) execute function check_before_work('recorded_at');
create trigger check_before_work before insert on photos for each row when (new.purpose = 'condition') execute function check_before_work('taken_at');
