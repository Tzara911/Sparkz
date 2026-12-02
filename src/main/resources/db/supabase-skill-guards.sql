-- REVIEW ONLY: run once in the Supabase SQL Editor. Never run automatically at startup.
-- Stops two copies of the same skill differing only by case/spaces (e.g. "Guitar" and " guitar")
-- when two users add a new skill at the same moment. The app already matches names
-- case-insensitively, and SkillCatalog.findOrCreate retries if this index rejects a duplicate.

-- 1. Check for existing duplicates first; merge them (repoint user_skills/match_requests) if any rows come back.
select lower(btrim(skill_name)) as name, array_agg(skill_id order by skill_id) as ids
from public.skills
group by lower(btrim(skill_name))
having count(*) > 1;

-- 2. Then add the guard.
create unique index if not exists skills_name_case_insensitive
    on public.skills (lower(btrim(skill_name)));
