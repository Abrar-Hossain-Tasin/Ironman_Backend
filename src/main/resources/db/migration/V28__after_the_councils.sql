-- Which kinds of messages reach an owner. No row: as the program has it, so everything but a new order.
-- The office gets its messages whatever stands here.
create table owner_messages (
  user_id    uuid not null references users(id),
  kind       text not null,                          -- the word of message_outbox.kind
  wanted     boolean not null,
  changed_at timestamptz not null default now(),
  primary key (user_id, kind)
);

-- Which number of the shop was changed, and what it was before: one row for each. The view all_changes knows only that there is a new version.
-- The words are those of SettingsService.NUMBERS. A new number of the shop needs a line here too, and SettingsTest sees if one is missing.
create view settings_changes as
select n.changed_at, n.changed_by, 'settings' as subject, 'version ' || n.version as about, k.what, null::uuid as order_id, k.old_value, k.new_value, n.reason
from shop_settings n join shop_settings b on b.version = n.version - 1 cross join lateral (values
  ('delivery_charge_on', case when b.delivery_charge_on then 'on' else 'off' end, case when n.delivery_charge_on then 'on' else 'off' end),
  ('same_day', case when b.same_day_on then 'on' else 'off' end, case when n.same_day_on then 'on' else 'off' end),
  ('pay_cuts', case when b.pay_cuts_allowed then 'on' else 'off' end, case when n.pay_cuts_allowed then 'on' else 'off' end),
  ('customers_see', case when b.customer_sees_delivery_man then 'on' else 'off' end, case when n.customer_sees_delivery_man then 'on' else 'off' end),
  ('following', case when b.follow_delivery_men then 'on' else 'off' end, case when n.follow_delivery_men then 'on' else 'off' end),
  ('delivery_charge', trim_scale(b.delivery_charge)::text, trim_scale(n.delivery_charge)::text),
  ('free_delivery_from', trim_scale(b.free_delivery_from)::text, trim_scale(n.free_delivery_from)::text),
  ('extra_trip_charge', trim_scale(b.extra_trip_charge)::text, trim_scale(n.extra_trip_charge)::text),
  ('change_amount', trim_scale(b.change_amount)::text, trim_scale(n.change_amount)::text),
  ('credit_limit', trim_scale(b.credit_limit)::text, trim_scale(n.credit_limit)::text),
  ('credit_days', b.credit_days::text, n.credit_days::text),
  ('loss_factor', b.loss_factor::text, n.loss_factor::text),
  ('claim_hours', b.claim_hours::text, n.claim_hours::text),
  ('answer_hours', b.answer_hours::text, n.answer_hours::text),
  ('search_hours', b.search_hours::text, n.search_hours::text),
  ('door_wait_minutes', b.door_wait_minutes::text, n.door_wait_minutes::text),
  ('refund_days', b.refund_days::text, n.refund_days::text),
  ('bkash_number', b.bkash_number::text, n.bkash_number::text),
  ('bkash_kind', b.bkash_kind::text, n.bkash_kind::text),
  ('shop_phone', b.shop_phone::text, n.shop_phone::text),
  ('shop_email', b.shop_email::text, n.shop_email::text),
  ('phone_order_copy', b.phone_order_copy::text, n.phone_order_copy::text),
  ('standing_minutes', b.standing_minutes::text, n.standing_minutes::text),
  ('weekly_day_off', b.weekly_day_off::text, n.weekly_day_off::text),
  ('same_day_pieces', b.same_day_pieces::text, n.same_day_pieces::text),
  ('piece_limit', b.default_piece_limit::text, n.default_piece_limit::text),
  ('same_day_price', case when b.same_day_type = 'percent' then trim_scale(b.same_day_value) || '%' else 'BDT ' || trim_scale(b.same_day_value) end, case when n.same_day_type = 'percent' then trim_scale(n.same_day_value) || '%' else 'BDT ' || trim_scale(n.same_day_value) end),
  ('follow_hours', to_char(b.follow_from, 'HH24:MI') || '-' || to_char(b.follow_until, 'HH24:MI'), to_char(n.follow_from, 'HH24:MI') || '-' || to_char(n.follow_until, 'HH24:MI'))
) as k(what, old_value, new_value)
where k.old_value is distinct from k.new_value
union all
select changed_at, changed_by, 'settings', 'version ' || version, 'settings', null, null, null, reason from shop_settings where version = 1;
