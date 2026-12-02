-- REVIEW ONLY. Never run automatically at application startup.
-- The Mailbox uses the EXISTING public.notifications table. Nothing here creates it.
--
-- 1) Read-only check: confirm columns, defaults and constraints match what the backend
--    writes (NotificationStore). Verified 2026-12-02: event_type is one of match_received /
--    match_accepted / match_declined / match_canceled (valid_notification_event), message is
--    non-blank, notification_id is an identity, and the backend role (postgres) owns the table,
--    so RLS (enabled, no policies) does not block it.
select column_name, data_type, is_nullable, column_default
from information_schema.columns
where table_schema = 'public' and table_name = 'notifications'
order by ordinal_position;

select conname, pg_get_constraintdef(oid)
from pg_constraint
where conrelid = 'public.notifications'::regclass;

-- 2) Optional indexes for the mailbox list and the header's unread badge.
-- create index if not exists notifications_recipient
--     on public.notifications(recipient_id, created_at desc);
-- create index if not exists notifications_unread
--     on public.notifications(recipient_id) where not is_read;

-- 3) Only the Spring backend should read/write notifications. If RLS is not already on,
-- enabling it with no policies blocks direct browser access through the anon key; the
-- backend's table-owner identity (e.g. postgres) is not affected.
-- alter table public.notifications enable row level security;
