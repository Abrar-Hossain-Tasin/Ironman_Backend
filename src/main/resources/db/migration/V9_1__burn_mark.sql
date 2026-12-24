-- V9_1__burn_mark.sql: a scorched piece gets a mark of its own, so nobody writes "old stain" for it. Step 3.3

set search_path to app;

alter table piece_conditions drop constraint piece_conditions_marks_check;
alter table piece_conditions add constraint piece_conditions_marks_check
  check (marks <@ array['old_stain', 'burn', 'hole', 'missing_button', 'tear', 'faded', 'other']);
