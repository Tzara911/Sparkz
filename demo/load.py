"""Render the canonical seed, or start a disposable demo from JSON."""
import argparse
import json
import os
from pathlib import Path
import subprocess
import tempfile

from catalog import CATALOG, HERE
from generate import summary
from validate import validate

ROOT = HERE.parent
PROFILE_FIELDS = "user_id username email first_name last_name school_name grade_year time_zone account_status onboarding_completed user_type bio"


def literal(value):
    if value is None:
        return "NULL"
    if isinstance(value, bool):
        return "TRUE" if value else "FALSE"
    if isinstance(value, int):
        return str(value)
    return "'" + value.replace("'", "''") + "'"


def catalog_sql():
    values = ",\n".join(f"    ({literal(s['name'])})" for s in CATALOG)
    return rf"""-- Generated from demo/skill_catalog.json by demo/load.py --catalog-sql.
-- Existing normalized duplicates stop this transaction for manual review.
begin;
create unique index if not exists skills_name_trimmed_unique
    on public.skills (lower(regexp_replace(regexp_replace(skill_name, '^\s+', ''), '\s+$', '')));
insert into public.skills (skill_name)
select v.name from (values
{values}
) as v(name)
where not exists (
    select 1 from public.skills s where lower(regexp_replace(regexp_replace(s.skill_name, '^\s+', ''), '\s+$', '')) = lower(v.name)
)
on conflict (lower(regexp_replace(regexp_replace(skill_name, '^\s+', ''), '\s+$', ''))) do nothing;
commit;
"""


def local_sql(data):
    sql = []
    def insert(table, columns, rows):
        rows = ["(" + ", ".join(map(literal, row)) + ")" for row in rows]
        for i in range(0, len(rows), 250):
            sql.append(f"insert into {table} ({', '.join(columns.split())}) values\n" +
                       ",\n".join(rows[i:i+250]) + ";")
    def records(table, columns, rows):
        insert(table, columns, ([r[c] for c in columns.split()] for r in rows))

    # All tables belong to a new H2 database. Request and session identities start at 1.
    insert("skills", "skill_id skill_name", ((s["id"], s["name"]) for s in CATALOG))
    sql.append(f"alter table skills alter column skill_id restart with {max(s['id'] for s in CATALOG)+1};")
    users = data["profiles"]
    records("profiles", PROFILE_FIELDS + " created_at updated_at",
            (dict(p, created_at="2025-08-20 12:00:00+00", updated_at="2025-08-25 12:00:00+00") for p in users))
    insert("user_skills", "user_id skill_id skill_type", ((p["user_id"], s, role) for p in users
                                                          for role in ("teach", "learn") for s in p[role]))
    slots = [(p["user_id"], *slot) for p in users for slot in p["slots"]]
    insert("profile_available_days", "user_id day_of_week", (row[:2] for row in slots))
    insert("profile_available_slots", "user_id day_of_week start_time end_time", slots)
    insert("blocked_users", "blocker_id blocked_id created_at",
           ((a, b, "2025-08-27 12:00:00+00") for a, b in data["blocked"]))
    records("match_requests", "sender_id receiver_id skill_id status created_at status_updated_at",
            (dict(r, created_at="2025-08-28 12:00:00+00", status_updated_at="2025-08-29 12:00:00+00")
             for r in data["requests"]))
    records("learning_sessions", "match_request_id proposed_by teacher_id learner_id scheduled_start scheduled_end "
            "mode location meeting_url status created_at", (dict(s, created_at="2025-08-30 12:00:00+00") for s in data["sessions"]))
    records("reviews", "session_id author_uid target_uid review_type score comments created_at", data["reviews"])
    return "\n".join(sql)+"\n"


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("fixture", nargs="?", type=Path, default=HERE / "presentation.json")
    parser.add_argument("--catalog-sql", action="store_true", help="print Supabase catalog-only SQL and exit")
    args = parser.parse_args()
    if args.catalog_sql:
        print(catalog_sql(), end="")
        return
    data = json.loads(args.fixture.read_text())
    validate(data)
    summary(data)
    jars = list((ROOT / "target").glob("sparkz-*.jar"))
    if len(jars) != 1:
        parser.exit(1, "Build the app first with ./mvnw -DskipTests package.\n")
    with tempfile.TemporaryDirectory(prefix="sparkz-demo-") as directory:
        seed = Path(directory) / "fixture.sql"
        seed.write_text(local_sql(data))
        # Empty working directory, allowlisted environment and explicit database isolate
        # the child from project .env files, Spring overrides and remote DB credentials.
        env = {k: os.environ[k] for k in ("PATH", "JAVA_HOME", "LANG", "SystemRoot") if k in os.environ}
        java = str(Path(env["JAVA_HOME"]) / "bin/java") if env.get("JAVA_HOME") else "java"
        cmd = [java, "-jar", str(jars[0]), "--spring.profiles.active=local", "--server.address=127.0.0.1",
               "--server.port=8092", "--spring.datasource.url=jdbc:h2:mem:issue72;MODE=PostgreSQL",
               "--spring.datasource.driver-class-name=org.h2.Driver", "--spring.datasource.username=sa",
               "--sparkz.local.demo-aliases=true",
               "--sparkz.local.demo-users="+",".join(p["user_id"] for p in data["profiles"]),
               "--spring.sql.init.data-locations="+seed.as_uri()]
        with subprocess.Popen(cmd, cwd=directory, env=env) as app:
            try:
                status = app.wait()
            except KeyboardInterrupt:
                app.terminate()
                app.wait()
                return
            if status:
                raise SystemExit(f"Demo application exited with status {status}.")


if __name__ == "__main__":
    main()
