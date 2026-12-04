# Local presentation demo

From the repository root, use a JDK 17+ and Python 3.10+. Build once, then start the checked-in presentation fixture.

```sh
./mvnw -DskipTests package
python3 demo/load.py
```

Open [local sign-in](http://127.0.0.1:8092/api/match-session). At the browser's HTTP Basic prompt, use one of these case-insensitive usernames with the password `local-demo`.

| Login username | Demo role |
|---|---|
| `Avery.Both` | Both teaching and learning (presenter) |
| `Uma.Teacher` | Teacher only |
| `Mira.Student` | Student only |

The JSON response shows the existing profile UUID. In the same browser open [Home](http://127.0.0.1:8092/). Every fixture profile can sign in with its UUID and the same password. Use a fresh private browser session to switch accounts. The launcher starts the existing local security configuration with CSRF protection, loopback binding and a fresh H2 in-memory database. It reads the fixture from disk and passes only generated inserts to the isolated app.

**Reset and cleanup.** Press Ctrl-C to stop the launcher. Its in-memory database disappears and the temporary SQL directory is removed. Run `python3 demo/load.py` again to restore the same JSON, including request IDs and statuses. Ordinary app and test startup use their existing data. To remove an optional generated fixture, delete the output file you selected.

## Presenter walkthrough

1. As Avery Moon (`avery.moon`), open both Home ranking panels. Data Cleaning leads teaching with **6** users, tied with Python. Algebra leads learning with **5**, tied with Differential Equations and Materials Science. The existing popular-skills API orders ties by name and counts active users across schools.
2. Open My Profile to see Avery's biography, school, year, and teaching and learning preferences. In Browse, filter by Python and teaching skills to find Dev Byrne, an eligible teacher without an existing request. Try Recommended matches from the Show menu. Uma Cole and Dev have identical skill preferences, Talia Ames overlaps on Python, and other profiles have unrelated interests.
3. In Match Requests, Incoming contains Mira Yang's pending Guitar request. Outgoing contains an accepted SQL match with Talia and a canceled Python request to Uma. Click **Reconnect** on Uma's card. A new pending row appears and the canceled request stays in history. Sign in as `Uma.Teacher` in a second private session to see the incoming request. Restart the launcher to repeat.
4. Avery has blocked Inez Reed. Profile UUID ending in `000a` is deactivated and `000b` is incomplete. Use the incomplete account to try onboarding, including typing a custom skill. The existing Browse and Match Request components render initials locally.

## Generate and verify

```sh
python3 demo/generate.py --size 12 --seed 72 --output /tmp/sparkz-12.json
python3 demo/generate.py --size 400 --seed 72 --output /tmp/sparkz-400.json
python3 demo/load.py /tmp/sparkz-12.json
python3 -m unittest discover -s demo
```

Use `--size 120 --seed 72 --output demo/presentation.json` to regenerate the presentation artifact. Each run checks references, uniqueness, account and role compatibility, availability, session participants and reviews, then prints active teaching and learning rankings. The loader repeats validation before startup. Fixture IDs are local. Add catalog entries with new IDs to keep older files reproducible.

| Seed 72 | Skill links | Requests | Sessions | Reviews | Deactivated |
|---:|---:|---:|---:|---:|---:|
| 12 users | 43 | 3 | 1 | 2 | 1 |
| 120 users | 555 | 74 | 88 | 106 | 4 |
| 400 users | 1,890 | 462 | 414 | 497 | 13 |

The presentation has 26 teacher-only, 37 learner-only, 55 dual-role and 2 unfinished profiles. Its 74 requests comprise 18 pending, 43 accepted and 13 canceled. Ten anchored profiles provide comparable edge cases. Other profiles sample two academic clusters plus independent electives. Requests sample eligible same-school contacts, independently of discovery scores. Names, biographies, email addresses, historical meetings and reviews are fictional. For offline evaluation, exclude the scripted presenter scenarios and treat unobserved pairs as unknown. The fixture has no empirical labels for recommendation quality.

## Standardized catalog

`skill_catalog.json` contains 164 skills in 15 categories. The categories guide generation. The application continues to store skills and role associations in its existing tables. Python, Java, SQL and Database Management have distinct identities.

The catalog-only Supabase seed is `src/main/resources/db/supabase-skill-catalog.sql`. Regenerate it with `python3 demo/load.py --catalog-sql > src/main/resources/db/supabase-skill-catalog.sql`. Review and test the script in a disposable PostgreSQL database. It lets PostgreSQL allocate IDs, retains existing spellings and relationships, and guards case and surrounding whitespace on future inserts. If existing rows collide, the transaction fails atomically. Inspect the implicated IDs and their references before deciding how to reconcile them. The demo launcher uses its own local IDs and has no Supabase loading mode.

**Attribution.** Class Central's taxonomy informed the coverage and vocabulary, including drawing, photography, music theory, supply chain management and project management. The Sparkz catalog adapts those concepts into a smaller list, reorganizes the categories and adds campus skills, languages and programming technologies. See [Class Central, A Taxonomy for Online Courses, pinned revision](https://github.com/classcentral/online-course-taxonomy/blob/b8ab99e0759be5a0e0e6a1b602bdb0b65eb0b7c3/README.md) and its [Creative Commons Attribution 4.0 International license](https://creativecommons.org/licenses/by/4.0/).

The supplementary sources provide occupational and university context. The fixture includes zero imported occupational records, course descriptions or student records. The ISU catalog's college list provided a cross-check on discipline coverage. See [O*NET database and licensing](https://www.onetcenter.org/database.html), [European Commission ESCO downloads](https://esco.ec.europa.eu/en/use-esco/download), [Illinois State University courses](https://catalog.illinoisstate.edu/courses) and [Illinois Wesleyan University catalog](https://www.iwu.edu/academics/catalog.html).
