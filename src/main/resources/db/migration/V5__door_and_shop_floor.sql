-- V5__door_and_shop_floor.sql: counts, pieces, handovers, and where every piece is. Step 1.3

set search_path to app;

-- One row: somebody counted the pieces of an order: at the door, in the shop, or the office changed a count with the customer's yes.
create table counts (
  id            uuid primary key default gen_random_uuid(),
  order_id      uuid not null references orders(id),
  kind          text not null check (kind in ('door', 'shop', 'office')),
  counted_by    uuid not null references users(id),
  agreed_name   text,                                       -- the customer, or the person the customer named
  agreed_how    text check (agreed_how in ('phone', 'slip', 'call')),   -- tap on the delivery man's phone, signed slip, call
  agreed_total  numeric(10,2),                               -- the amount that was on the screen or the slip at the yes. The bill is the server's own sum
  slip_number   text,
  reason        text,
  counted_at    timestamptz not null,
  saved_at      timestamptz not null default now(),
  struck_at     timestamptz,                                 -- typed for the wrong order: struck out before the bag is opened, then counted again
  struck_by     uuid references users(id),
  struck_reason text,
  unique (id, order_id),
  constraint count_needs_a_yes check (kind = 'shop' or num_nonnulls(agreed_name, agreed_how, agreed_total) = 3),
  constraint slip_has_a_number check (agreed_how is distinct from 'slip' or slip_number is not null),
  constraint new_count_has_a_reason check (kind <> 'office' or reason is not null),
  constraint struck_count_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason) in (0, 3))
);
create unique index one_door_count on counts(order_id) where kind = 'door' and struck_at is null;
create unique index slip_number_once on counts(slip_number) where struck_at is null;
create index counts_order on counts(order_id);
call keep_history('counts', 'clear:agreed_name', 'once:struck_at', 'once:struck_by', 'once:struck_reason');

-- One row: how many pieces of one line were counted.
create table count_lines (
  count_id       uuid not null,
  order_id       uuid not null,
  order_item_id  uuid not null,
  quantity       integer not null check (quantity >= 0),
  primary key (count_id, order_item_id),
  foreign key (count_id, order_id) references counts(id, order_id),
  foreign key (order_item_id, order_id) references order_items(id, order_id)
);
call keep_history('count_lines');

-- The number on a bag belongs to one order until the bag is opened. Then the bag is empty and can go out again.
create unique index bag_number_in_use on orders(upper(bag_number)) where status in ('picked_up', 'in_shop');

-- One row: one piece of clothing, from the count at the door on. It gets its tag when the bag is opened.
-- A piece is where its part or order is. Only a piece that is somewhere else has a mark.
create table pieces (
  id                 uuid primary key default gen_random_uuid(),
  order_id           uuid not null references orders(id),
  order_item_id      uuid not null,
  tag_number         integer check (tag_number > 0),
  price              numeric(10,2) not null check (price >= 0),  -- what the customer pays for this piece now
  price_reason       text,                                       -- why it is not the price of the line
  mark               text check (mark in ('waiting',             -- for the customer's answer
                                          'again_cleaning', 'again_ironing',   -- sent back by the packer
                                          'refused',             -- goes back untouched
                                          'missing', 'lost',     -- not found; counts as lost
                                          'not_handed_over',     -- the count was wrong, it never came
                                          'typed_by_mistake')),  -- its count was struck out, it never was in this order
  is_extra           boolean not null default false,             -- found in the bag, but not in the count at the door
  ironer_id          uuid references users(id),                  -- only if another ironer has it than the rest
  arrived_at         timestamptz,                                -- at the packer
  accepted_at        timestamptz,                                -- by the packer, and packed
  accepted_by        uuid references users(id),
  round              integer not null default 1 check (round > 0), -- goes up when a packed piece must be worked on again: a new round is paid again
  later_agreed_at    timestamptz,                                -- the customer takes the finished pieces first
  delivery_stop_id   uuid,                                       -- the visit it left the shop with; empty again when it comes back
  missing_since      timestamptz,
  last_place         text,                                       -- where it was before it was missed, and who had it
  last_person_id     uuid references users(id),
  created_at         timestamptz not null default now(),
  version            integer not null default 0,
  unique (id, order_id),
  foreign key (order_item_id, order_id) references order_items(id, order_id),
  foreign key (delivery_stop_id, order_id) references stops(id, order_id),
  constraint accepted_has_a_name check ((accepted_at is null) = (accepted_by is null)),
  constraint only_good_pieces_are_packed check (accepted_at is null or mark is null or mark = 'refused'),
  constraint only_packed_pieces_leave check (delivery_stop_id is null or accepted_at is not null),
  constraint missing_has_a_last_place check ((coalesce(mark, '') in ('missing', 'lost')) = (missing_since is not null and last_place is not null)),
  constraint free_pieces check (price = 0 or coalesce(mark, '') not in ('refused', 'lost', 'not_handed_over', 'typed_by_mistake')),
  constraint struck_before_the_bag_is_opened check (coalesce(mark, '') <> 'typed_by_mistake' or (tag_number is null and arrived_at is null)),
  constraint other_price_has_a_reason check (price > 0 or price_reason is not null)
);
create index pieces_order on pieces(order_id);
create index pieces_line on pieces(order_item_id);
create index pieces_marked on pieces(mark) where mark in ('waiting', 'again_cleaning', 'again_ironing', 'missing');
create unique index tag_number_in_use on pieces(tag_number) where accepted_at is null;   -- a tag is free again when its piece is packed
call keep_rows('pieces', 'id', 'order_id', 'order_item_id', 'is_extra', 'created_at');

-- One row: bags or a parcel changed hands between the shop and a delivery man. Both names are saved.
create table handovers (
  id                uuid primary key default gen_random_uuid(),
  order_id          uuid not null references orders(id),
  stop_id           uuid not null,
  direction         text not null check (direction in ('into_shop', 'out_of_shop', 'back_to_shop')),
  delivery_man_id   uuid not null references users(id),
  shop_person_id    uuid not null references users(id),
  bag_count         integer not null check (bag_count > 0),
  amount_due        numeric(10,2),                              -- told to the delivery man with the parcel
  handed_at         timestamptz not null,
  saved_at          timestamptz not null default now(),
  struck_at         timestamptz,                                -- typed for the wrong bag
  struck_by         uuid references users(id),
  struck_reason     text,
  foreign key (stop_id, order_id) references stops(id, order_id),
  constraint struck_handover_has_a_reason check (num_nonnulls(struck_at, struck_by, struck_reason) in (0, 3)),
  constraint two_people check (delivery_man_id <> shop_person_id),
  constraint parcel_shows_the_amount check (direction <> 'out_of_shop' or amount_due is not null)
);
create index handovers_order on handovers(order_id);
call keep_history('handovers', 'once:struck_at', 'once:struck_by', 'once:struck_reason');

-- Where every piece is, and who has it. Nothing is stored twice: the place follows from the piece, its part and its order.
create view piece_places as
select p.id as piece_id, p.order_id, p.order_item_id, i.part_id, p.tag_number, w.place,
  case w.place
    when 'with_delivery_man_to_shop' then (select s.delivery_man_id from stops s
      where s.order_id = p.order_id and s.kind = 'pickup' and s.state = 'done' order by s.trip_number desc limit 1)
    when 'with_delivery_man_back' then coalesce((select h.delivery_man_id from handovers h      -- who took it, not who shall take it
      where h.order_id = p.order_id and h.stop_id = p.delivery_stop_id and h.direction = 'out_of_shop' and h.struck_at is null order by h.handed_at desc limit 1), back.delivery_man_id)
    when 'ironing' then coalesce(p.ironer_id, op.ironer_id)
    when 'missing' then p.last_person_id
  end as person_id
from pieces p
join orders o on o.id = p.order_id
join order_items i on i.id = p.order_item_id
join order_parts op on op.id = i.part_id
left join stops back on back.id = p.delivery_stop_id
cross join lateral (select case
    when p.mark in ('missing', 'lost', 'not_handed_over') then p.mark
    when back.state = 'done'               then 'with_customer'
    when p.delivery_stop_id is not null    then 'with_delivery_man_back'
    when o.status = 'picked_up'            then 'with_delivery_man_to_shop'
    when p.mark = 'waiting'                then 'waiting_for_customer'
    when p.accepted_at is not null         then 'packed'
    when p.mark = 'again_cleaning'         then 'cleaning'
    when p.mark = 'again_ironing'          then 'ironing'
    when op.step = 'waiting'               then 'not_opened'
    when p.mark = 'refused'                then 'final_check'
    when op.step = 'ready'                 then 'final_check'
    else op.step
  end as place) w
where p.mark is distinct from 'typed_by_mistake';
