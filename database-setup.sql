-- Once for every new place (this computer, the test place, the shop), by hand, before the first start,
-- and once more after a backup was put back: a backup does not hold the password.
-- Run it in the empty database as its owner. Write a long password of your own instead of replace-me.
-- The tables come later, by themselves, from src/main/resources/db/migration.

do $$ begin
  -- What the backend may do. The files in db/migration give the rights to this role.
  if not exists (select 1 from pg_roles where rolname = 'ironman_app') then
    create role ironman_app nologin;
  end if;
  -- The login of the backend
  if not exists (select 1 from pg_roles where rolname = 'ironman_backend') then
    create role ironman_backend login in role ironman_app;
  end if;
end $$;
alter role ironman_backend password 'replace-me';
alter role ironman_backend set search_path = app;
