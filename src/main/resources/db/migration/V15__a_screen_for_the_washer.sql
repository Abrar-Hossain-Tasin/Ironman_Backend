-- V15__a_screen_for_the_washer.sql: the owner's wish of 2026-12-25. A washer who wants to can sign in, and marks the washing.
-- Without a password everything stays as it was: the shift lead marks it.

set search_path to app;

alter table users drop constraint washer_has_no_password;

-- The washer has finished, and the shift lead gives it to an ironer. Empty again as soon as it goes on or back
alter table order_parts add column washed_at timestamptz;
