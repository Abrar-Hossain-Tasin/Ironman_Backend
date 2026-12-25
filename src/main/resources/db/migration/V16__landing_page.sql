-- V16__landing_page.sql: the client's wish of 2026-12-25. The office itself decides what stands at the top of the landing page, whether it moves,
-- and what opens as soon as somebody comes in: a notice, a promotion or a sale.
-- The English texts may be empty. Then the Bangla ones are shown.

set search_path to app;

-- One row: a picture for the landing page. Everybody may see it, so it never lies with the photos of the clothes. It is never changed:
-- a new picture is a new row, and one that nothing shows any more is deleted at night.
create table landing_pictures (
  id             uuid primary key default gen_random_uuid(),
  jpeg           bytea not null check (octet_length(jpeg) between 1 and 4000000),
  added_by       uuid not null references users(id),
  added_at       timestamptz not null default now()
);
grant delete on landing_pictures to ironman_app;

-- The only row: how the landing page behaves.
create table landing_page (
  id             integer primary key default 1 check (id = 1),
  hero_moves     boolean not null default true,                 -- false: only the first slide is shown, and it stands still
  changed_by     uuid references users(id),                     -- empty: as it was at the beginning
  updated_at     timestamptz not null default now()
);
create trigger set_updated_at before update on landing_page for each row execute function set_updated_at();

-- One row: what the top of the landing page says, with a picture beside it.
create table hero_slides (
  id             uuid primary key default gen_random_uuid(),
  title          text check (btrim(title) <> ''),
  title_bn       text not null check (btrim(title_bn) <> ''),
  title_end      text check (btrim(title_end) <> ''),           -- the last words of the title, in red
  title_end_bn   text check (btrim(title_end_bn) <> ''),
  text           text check (btrim(text) <> ''),
  text_bn        text check (btrim(text_bn) <> ''),
  drawing        text not null default 'iron' check (drawing in ('iron', 'van', 'machine')),   -- shown if there is no picture
  picture_id     uuid references landing_pictures(id),
  display_order  integer not null default 0,
  is_active      boolean not null default true,
  changed_by     uuid references users(id),                     -- empty: as it was at the beginning
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now()
);
create trigger set_updated_at before update on hero_slides for each row execute function set_updated_at();

-- One row: a notice, a promotion or a sale, for some days. Whoever closed it sees it again after a change.
create table announcements (
  id             uuid primary key default gen_random_uuid(),
  kind           text not null check (kind in ('notice', 'promotion', 'sale')),
  title          text check (btrim(title) <> ''),
  title_bn       text not null check (btrim(title_bn) <> ''),
  text           text check (btrim(text) <> ''),
  text_bn        text check (btrim(text_bn) <> ''),
  picture_id     uuid references landing_pictures(id),
  coupon_id      uuid references coupons(id),                   -- its code is shown for as long as it can be used
  opens          boolean not null default true,                 -- by itself, as soon as somebody comes in. false: only a line at the top
  first_day      date not null,
  last_day       date,                                          -- this day too. Empty: until somebody switches it off
  is_active      boolean not null default true,
  changed_by     uuid not null references users(id),
  created_at     timestamptz not null default now(),
  updated_at     timestamptz not null default now(),
  constraint announcement_days check (last_day >= first_day)
);
create trigger set_updated_at before update on announcements for each row execute function set_updated_at();

-- The first three slides. The office can change them
insert into landing_page default values;
insert into hero_slides (title, title_bn, title_end, title_end_bn, text, text_bn, drawing, display_order) values
  ('Your clothes, washed and ironed,', 'আপনার কাপড় ধুয়ে, ইস্ত্রি করে', 'back at your door', 'আবার আপনার দরজায়',
   'You only book, we do the rest. And you always see where your clothes are.',
   'আপনি শুধু বুক করুন, বাকি কাজ আমাদের। কাপড় কোথায় আছে, সব সময় দেখতে পাবেন।', 'iron', 1),
  ('No time for the laundry?', 'কাপড় কাচার সময় নেই?', 'We come and collect it', 'আমরাই এসে নিয়ে যাব',
   'You do not have to go to a shop, and you never stand in a line.',
   'দোকানে যেতে হবে না, লাইনেও দাঁড়াতে হবে না।', 'van', 2),
  ('From the everyday shirt', 'রোজকার শার্ট থেকে', 'to the wedding saree', 'বিয়ের শাড়ি পর্যন্ত',
   'Washing, ironing, steam and dry cleaning: every piece gets the care that it needs.',
   'ধোয়া, ইস্ত্রি, স্টিম আর ড্রাই ক্লিনিং: যে কাপড়ের যেমন যত্ন দরকার।', 'machine', 3);
