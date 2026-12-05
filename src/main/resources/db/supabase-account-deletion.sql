-- REVIEW ONLY. Never run automatically at application startup. Run once in the Supabase SQL Editor.
-- Account deletion (DELETE /api/profiles/me, AccountDeletionService).
--
-- A deleted user's own data is removed. Shared history stays for the other person with the deleted
-- user's id set to null, and the app shows them as "Deleted User":
--   match_requests.sender_id / receiver_id, learning_sessions.teacher_id / learner_id / proposed_by,
--   reviews.author_uid (reviews the deleted user GAVE stay; reviews they RECEIVED are deleted),
--   user_block_events.blocker_id / blocked_id (block history is kept for moderation).
-- Everything else (skills, availability, blocks, their own notifications) is deleted by the service
-- itself, so it does not depend on those tables' ON DELETE settings.

-- 1) Read-only check first: every foreign key that points at profiles or auth.users.
--    Anything listed here that is not handled below or by AccountDeletionService will block deletion.
select c.conrelid::regclass as table_name, c.conname, pg_get_constraintdef(c.oid) as definition
from pg_constraint c
where c.contype = 'f' and c.confrelid in ('public.profiles'::regclass, 'auth.users'::regclass)
order by 1, 2;

-- 2) The change. Runs in one transaction: either every column is switched or none is.
begin;

-- Drops whatever foreign key currently sits on <table>.<column> (its name may differ from the default),
-- then re-adds it as ON DELETE SET NULL and allows null in the column.
create or replace function pg_temp.set_null_on_profile_delete(tbl text, col text) returns void as $$
declare fk text;
begin
    for fk in
        select con.conname from pg_constraint con
        join pg_attribute a on a.attrelid = con.conrelid and a.attnum = any (con.conkey)
        where con.contype = 'f' and con.conrelid = ('public.' || tbl)::regclass
          and array_length(con.conkey, 1) = 1 and a.attname = col
    loop
        execute format('alter table public.%I drop constraint %I', tbl, fk);
    end loop;
    execute format('alter table public.%I alter column %I drop not null', tbl, col);
    execute format('alter table public.%I add constraint %I foreign key (%I) references public.profiles(user_id) on delete set null',
                   tbl, tbl || '_' || col || '_fkey', col);
end $$ language plpgsql;

select pg_temp.set_null_on_profile_delete('match_requests', 'sender_id');
select pg_temp.set_null_on_profile_delete('match_requests', 'receiver_id');
select pg_temp.set_null_on_profile_delete('learning_sessions', 'teacher_id');
select pg_temp.set_null_on_profile_delete('learning_sessions', 'learner_id');
select pg_temp.set_null_on_profile_delete('reviews', 'author_uid');
-- Block history is kept for moderation: a deleted user's side of each event becomes null.
select pg_temp.set_null_on_profile_delete('user_block_events', 'blocker_id');
select pg_temp.set_null_on_profile_delete('user_block_events', 'blocked_id');
-- proposed_by has no foreign key; the service sets it to null itself.
alter table public.learning_sessions alter column proposed_by drop not null;

commit;

-- 3) The backend (role postgres) deletes the sign-in from auth.users in the same transaction.
--    Confirm it is allowed to (expect true). If false, deletion fails and rolls back; nothing is lost.
select has_table_privilege('auth.users', 'DELETE') as backend_can_delete_auth_users;
