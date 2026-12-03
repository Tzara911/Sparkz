-- Run manually in the Supabase SQL Editor before deploying the teacher rating preference.
alter table profiles
    add column if not exists min_student_rating double precision
    check (min_student_rating between 1 and 5);
