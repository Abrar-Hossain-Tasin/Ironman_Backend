-- V19__after_the_critics.sql: what the critics found that needs the database, see docs/CRITICS_REPORT.md

set search_path to app;

-- One tap on "Confirm booking" is one order. On bad internet the order can arrive while its answer gets lost, and the customer taps again.
alter table orders add column booking_key uuid;
create unique index one_order_for_a_booking on orders(customer_id, booking_key) where booking_key is not null;
