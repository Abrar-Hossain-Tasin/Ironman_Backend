-- For LoadTest, on its own test database only: copies every order that is there until a year of them exists.
-- Everything that hangs on an order is copied with it, whatever tables there are. New ids are made from the old id
-- and the number of the copy, so all rows of a copy still belong together.
set search_path = app;
set session_replication_role = replica; -- the rules of the database would check each row, and stop a copy of an old day

do $$
declare
  copies constant int := %d;
  a_day constant int := greatest(1, copies / 360);
  tables regclass[] := array['app.orders'::regclass];
  more regclass[];
  t regclass;
  columns text;
  answers text;
begin
  loop
    select array_agg(distinct c.conrelid::regclass) into more from pg_constraint c
      where c.contype = 'f' and c.confrelid = any(tables) and not c.conrelid = any(tables) and c.conrelid <> 'app.users'::regclass;
    exit when more is null;
    tables := tables || more;
  end loop;
  foreach t in array tables loop
    -- a check of a text (an order number has a certain form) would refuse "IRM-1/17"
    select string_agg(format('drop constraint %%I', conname), ', ') into answers from pg_constraint where conrelid = t and contype = 'c';
    if answers is not null then execute format('alter table %%s %%s', t, answers); end if;
    select string_agg(quote_ident(a.attname), ', ' order by a.attnum),
      string_agg(case
        when a.atttypid = 'uuid'::regtype and (a.attname = 'id' or exists (select 1 from pg_constraint f where f.contype = 'f' and f.conrelid = t
          and a.attnum = any(f.conkey) and f.confrelid = any(tables))) then format('case when x.%%1$I is not null then md5(x.%%1$I::text || n)::uuid end', a.attname)
        when a.atttypid = 'timestamptz'::regtype then format('x.%%I - (1 + n / %%s) * interval ''1 day''', a.attname, a_day)
        when a.atttypid = 'date'::regtype then format('x.%%I - (1 + n / %%s)', a.attname, a_day)
        when a.atttypid in ('text'::regtype, 'varchar'::regtype) and u.found then format('x.%%I || ''/'' || n', a.attname)
        when a.atttypid in ('int4'::regtype, 'int8'::regtype) and (u.found and (a.attname = 'id' or a.attname ~ 'number')) and not a.attname ~ 'trip|line'
          then format('x.%%I + n * 100000', a.attname)
        else format('x.%%I', a.attname) end, ', ' order by a.attnum) into columns, answers
      from pg_attribute a cross join lateral (select exists (select 1 from pg_index i where i.indrelid = t and i.indisunique and a.attnum = any(i.indkey::int2[])) as found) u
      where a.attrelid = t and a.attnum > 0 and not a.attisdropped and a.attgenerated = '';
    execute format('create temp table copied as select * from %%s', t);
    execute format('insert into %%s (%%s) overriding system value select %%s from copied x, generate_series(1, %%s) n', t, columns, answers, copies);
    drop table copied;
  end loop;
end $$;

analyze;
