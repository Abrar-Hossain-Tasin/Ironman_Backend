-- V13__first_password.sql: the office types the first password of somebody and knows it. Part 8

set search_path to app;

-- true from the moment the office types a password until the person chooses an own one
alter table users add column password_from_office boolean not null default false;
