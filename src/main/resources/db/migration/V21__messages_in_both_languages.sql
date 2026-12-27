-- V21__messages_in_both_languages.sql: a message can be read in the language that the page has now, see docs/CRITICS_ROUND_2.md

set search_path to app;

-- title and body have the English words, or what somebody has typed. Messages from before stay in the one language they were written in.
alter table notifications add column title_bn text, add column body_bn text;
