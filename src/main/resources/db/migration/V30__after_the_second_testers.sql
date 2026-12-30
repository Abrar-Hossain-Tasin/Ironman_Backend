-- What the testers missed in their second round on 29 December 2026: the tick of a piece that comes back by a wrong tap, and other clothes before the pickup.

-- When the packer had put the piece on the table, before it was sent back. Taken back, it has its tick again, or none if it had none.
alter table piece_checks add column arrived_before timestamptz;

-- Who has tapped "Washed". The box with the wrong taps shows everybody only the own ones.
alter table order_parts add column washed_by uuid references users;

-- The customer calls before the pickup: "one shirt more". Until then the number of a line can change, afterwards the pieces are what counts.
drop trigger guard_rows on order_items;
call keep_history('order_items', 'clear:notes', 'watched:quantity');

create function check_booked_quantity() returns trigger language plpgsql set search_path = app, pg_temp as $$
begin
  if new.quantity is distinct from old.quantity
     and exists (select 1 from orders where id = new.order_id and (picked_up_at is not null or status = 'cancelled')) then
    perform refuse('history_stays', 'What was booked stays as it was after the pickup');
  end if;
  return new;
end $$;
create trigger check_booked_quantity before update of quantity on order_items for each row execute function check_booked_quantity();
create constraint trigger order_adds_up_again after update of quantity on order_items deferrable initially deferred
  for each row execute function check_order('order_id');
