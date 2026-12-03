-- Apply this to Supabase if blocked_users does not already exist.
-- DiscoveryService and MatchStore already query this table.
create table if not exists public.blocked_users (
    blocker_id uuid not null references public.profiles(user_id) on delete cascade,
    blocked_id uuid not null references public.profiles(user_id) on delete cascade,
    created_at timestamptz not null default current_timestamp,
    primary key (blocker_id, blocked_id),
    check (blocker_id <> blocked_id)
);
