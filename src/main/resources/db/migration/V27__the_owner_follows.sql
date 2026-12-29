-- The owner decides whether customers see a delivery man on the map, and whether the shop follows him through the whole working day.

alter table shop_settings
  add column customer_sees_delivery_man boolean not null default true,    -- only on the way to the own door
  add column follow_delivery_men        boolean not null default false,
  add column following_since            timestamptz,                         -- before it nothing is missing
  add column follow_from                time not null default '09:00',    -- before and after these hours nobody is followed
  add column follow_until               time not null default '22:00',
  add column standing_minutes           integer not null default 20 check (standing_minutes between 5 and 240),
  add constraint followed_since_a_moment check (follow_delivery_men = (following_since is not null)),
  add constraint follow_ends_on_the_same_day check (follow_from < follow_until);

-- One row: where a delivery man was at one moment of his working day. Deleted after 30 days.
create table way_points (
  id              bigint generated always as identity primary key,
  delivery_man_id uuid not null references users(id),
  latitude        numeric(10,7) not null check (latitude between -90 and 90),
  longitude       numeric(10,7) not null check (longitude between -180 and 180),
  accuracy        numeric(8,2),                                           -- in metres, if the phone knows it
  found_at        timestamptz not null
);
create index way_points_of_a_day on way_points (delivery_man_id, found_at);
create index way_points_by_age on way_points (found_at);
grant delete on way_points to ironman_app;

-- One row: from here on no place came, and the office was told. Deleted after 30 days.
create table way_gaps (
  id              uuid primary key default gen_random_uuid(),
  delivery_man_id uuid not null references users(id),
  reason          text not null check (reason in ('switched_off', 'not_allowed', 'fake', 'silent')),
  began_at        timestamptz not null,
  ended_at        timestamptz,
  told_at         timestamptz,
  constraint gap_ends_after_it_began check (ended_at >= began_at)
);
create unique index one_open_gap on way_gaps (delivery_man_id) where ended_at is null;
create index way_gaps_of_a_day on way_gaps (delivery_man_id, began_at);
grant delete on way_gaps to ironman_app;
