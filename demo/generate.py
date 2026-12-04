"""Build deterministic, fictional Sparkz exchanges. Python 3.10+, standard library."""
import argparse
from collections import Counter, defaultdict
from datetime import datetime, timedelta, timezone
import json
from pathlib import Path
import random
from uuid import UUID

from catalog import GROUPS, NAMES, SCHOOLS
from validate import validate

FIRST = "Ada Anika Ari Avery Bao Cam Carmen Cleo Dara Dev Eden Eli Erin Hana Hugo Imani Inez Ira Jae Jules Kai Kenji Lena Lila Luca Mara Mei Milo Mira Noor Nia Omar Ravi Remy Rosa Sam Talia Theo Uma Wren Yara Zuri".split()
LAST = "Ames Bell Brooks Byrne Chen Cole Costa Cruz Dale Diaz Ellis Fox Gao Gray Hale Hill Ito Jain Kim Lane Lee Lin Liu Malik Moon Mora Moss Ng Okafor Ortiz Park Patel Reed Reyes Shah Stone Tran Vega West Wong Wu Yang".split()
HOBBIES = ["binding sketchbooks", "playing pickup soccer", "baking sourdough", "walking the prairie trail",
           "making zines", "going to jazz shows", "birdwatching", "repairing bikes", "rowing", "playing chess",
           "collecting field recordings", "cooking with friends", "helping at the campus garden"]
# The first group anchors repeatable UI scenarios. All other preferences are sampled.
ANCHORS = [
    (["Guitar", "Public Speaking", "Piano"], ["Python", "SQL", "Statistics"]),
    (["Python", "Data Cleaning", "Statistics"], []),
    ([], ["Guitar", "Songwriting", "Ear Training"]),
    (["SQL", "Database Management", "Python"], ["Public Speaking"]),
    (["Python", "Data Cleaning", "Statistics"], []),
    (["Python", "Web Development"], ["Drawing", "Spanish"]),
    ([], ["Guitar", "Photography", "Music Production"]),
    (["Drawing", "Painting", "Photography"], ["Piano", "Art History"]),
    (["Ecology", "Botany", "Soil Science"], ["Geology", "Conservation Biology"]),
    (["Java", "Python"], ["Guitar", "Calculus"]),
]


PROJECTS = {
    "Computer Science": "I help maintain our club website.",
    "AI and Data": "For my seminar I am comparing how people label the same images.",
    "Mathematics": "A good puzzle can keep me at the whiteboard past dinner.",
    "Physical Science": "I keep a notebook of questions from lab.",
    "Life and Environmental Science": "My favorite assignment so far involved mapping native plants.",
    "Engineering": "I spend most lab afternoons in the makerspace.",
    "Business": "This term I am helping a student co-op plan its budget.",
    "Art and Design": "My studio desk is covered in color studies.",
    "Music and Performance": "I volunteer backstage between rehearsals.",
    "Languages": "I organize a conversation table over lunch.",
    "Humanities": "My seminar project started with a box of old letters.",
    "Social Science": "I'm designing a campus survey with my methods class.",
    "Education": "My classmates and I trade lesson plans after practicum.",
    "Communication and Media": "I work on the campus magazine between classes.",
    "Health and Community": "I help organize events for our campus wellness club.",
}
CATEGORY = {sid: group for group, skills in GROUPS.items() for sid in skills}


def biography(rng, teach, learn):
    parts = [PROJECTS[CATEGORY[rng.choice(teach or learn)]]]
    if teach:
        skill = NAMES[rng.choice(teach)]
        parts.append(rng.choice([f"Bring your questions about {skill} to office hours.",
                                 f"I run practice sessions in {skill}.", f"I tutor friends in {skill}.",
                                 f"My study group put me in charge of {skill}."]))
    if learn:
        skill = NAMES[rng.choice(learn)]
        parts.append(rng.choice([f"I'm looking for a study partner for {skill}.",
                                 f"This semester I'm making time for {skill}.",
                                 f"I'd love a beginner's introduction to {skill}."]))
    hobby = rng.choice(HOBBIES)
    parts.append(rng.choice([f"Weekends usually find me {hobby}.", f"After class I like {hobby}.",
                             f"Ask me about {hobby} if we finish early."]))
    return " ".join(parts)


def generate(size, seed):
    rng = random.Random(seed)
    names = rng.sample([(f, l) for f in FIRST for l in LAST], 400)[:size]
    ids = {label: key for key, label in NAMES.items()}
    users = []
    for i, (first, last) in enumerate(names):
        school = rng.choices(SCHOOLS, weights=[5, 4, 1])[0]
        if i < len(ANCHORS):
            school = SCHOOLS[0 if i < 7 else (1 if i in (7, 9) else 2)]
            teach, learn = [[ids[n] for n in group] for group in ANCHORS[i]]
        else:
            primary, secondary = rng.sample(list(GROUPS), 2)
            # A mix of related skills, secondary interests, and independent electives.
            pools = [GROUPS[primary], GROUPS[secondary], list(NAMES)]
            count = rng.choices([2, 3, 4, 5, 6, 8, 10], weights=[2, 3, 5, 5, 4, 2, 1])[0]
            choices = []
            while len(choices) < count:
                key = rng.choice(rng.choices(pools, weights=[6, 3, 2])[0])
                if key not in choices:
                    choices.append(key)
            split = rng.choice([0, count, rng.randrange(1, count), rng.randrange(1, count)])
            teach, learn = choices[:split], choices[split:]
        complete = i != 10 and (i < 12 or rng.random() > .025)
        active = i != 9 and (i < 12 or rng.random() > .035)
        if not complete:
            teach, learn = [], []
        days = sorted(rng.sample(range(1, 8), rng.randint(1, 5))) if complete else []
        slots = []
        for day in days:
            start = rng.choice([8, 9, 11, 13, 15, 17, 19])
            slots.append([day, f"{start:02}:00", f"{start + rng.choice([1, 2]):02}:00"])
        username = f"{first.lower()}.{last.lower()}"
        users.append(dict(user_id=str(UUID(int=i+1)), username=username, email=username+"@example.org",
                          first_name=first, last_name=last, school_name=school,
                          grade_year=rng.choice(["Freshman", "Sophomore", "Junior", "Senior"]) if complete else None,
                          time_zone=rng.choices(["America/Chicago", "America/New_York", "America/Denver"],
                                                weights=[18, 1, 1])[0],
                          account_status="active" if active else "deactivated", onboarding_completed=complete,
                          user_type=("both" if teach and learn else "teacher" if teach else "student") if complete else None,
                          bio=biography(rng, teach, learn) if complete else None,
                          teach=teach, learn=learn, slots=slots))
    requests, sessions, reviews = [], [], []
    blocked = [[users[0]["user_id"], users[5]["user_id"]]]
    used = {frozenset(blocked[0])}

    def request(sender, receiver, skill, status):
        a, b = sender["user_id"], receiver["user_id"]
        used.add(frozenset([a, b]))
        requests.append(dict(request_id=len(requests)+1, sender_id=a, receiver_id=b, skill_id=skill, status=status))

    request(users[0], users[1], ids["Python"], "canceled")
    request(users[2], users[0], ids["Guitar"], "pending")
    request(users[0], users[3], ids["SQL"], "accepted")
    teachers = defaultdict(list)
    for user in users[7:]:
        if user["account_status"] == "active":
            for skill in user["teach"]:
                teachers[user["school_name"], skill].append(user)
    for user in users[7:]:
        if user["account_status"] != "active":
            continue
        interests = user["learn"][:]
        rng.shuffle(interests)
        for skill in interests[:rng.randint(1, 4)]:
            partners = [p for p in teachers[user["school_name"], skill]
                        if p != user and frozenset([user["user_id"], p["user_id"]]) not in used]
            if partners:
                request(user, rng.choice(partners), skill, rng.choice(["pending", "canceled", "accepted", "accepted"]))
    for req in requests:
        if req["status"] != "accepted":
            continue
        teacher, learner = req["receiver_id"], req["sender_id"]
        for k in range(rng.randint(1, 3)):
            sid = len(sessions)+1
            start = datetime(2025, 9, 1, 15, tzinfo=timezone.utc) + timedelta(days=k*7 + req["request_id"]%60,
                                                                               minutes=30*(req["request_id"]%8))
            online = rng.random() < .5
            sessions.append(dict(session_id=sid, match_request_id=req["request_id"], proposed_by=learner,
                                 teacher_id=teacher, learner_id=learner, scheduled_start=start.isoformat(),
                                 scheduled_end=(start+timedelta(minutes=50)).isoformat(), status="accepted",
                                 mode="online" if online else "in-person", location=None if online else "Library study room",
                                 meeting_url="https://example.org/study" if online else None))
            for author, target, role in [(learner, teacher, "teacher"), (teacher, learner, "student")]:
                if sid > 1 and rng.random() < .4:
                    continue
                score = (5 if role == "teacher" else 2) if req["request_id"] == 3 else rng.choices(
                    [1, 2, 3, 4, 5], weights=[1, 2, 3, 5, 6])[0]
                topic = NAMES[req["skill_id"]]
                comments = ([f"The {topic} exercise made sense once we worked through it together.",
                             f"We came prepared with good questions about {topic}."]
                            if score >= 4 else [f"I would have liked more time practicing {topic}.",
                                                f"We could agree on a narrower {topic} goal next time."])
                reviews.append(dict(session_id=sid, author_uid=author, target_uid=target, review_type=role,
                                    score=score, comments=rng.choice(comments),
                                    created_at=(start+timedelta(hours=2)).isoformat()))
    return dict(seed=seed, profiles=users, blocked=blocked, requests=requests, sessions=sessions, reviews=reviews)


def summary(data):
    users = data["profiles"]
    print(f'{len(users)} profiles, {len(data["requests"])} requests, {len(data["sessions"])} sessions, '
          f'{len(data["reviews"])} reviews. Roles: {dict(Counter(p["user_type"] for p in users))}')
    for role in ("teach", "learn"):
        counts = Counter(NAMES[s] for p in users if p["account_status"] == "active" for s in p[role])
        ranked = sorted(counts.items(), key=lambda item: (-item[1], item[0].lower()))
        print(f'{role} ({len(counts)} distinct): {ranked[:10]}')


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--size", type=int, choices=[12, 120, 400], default=120)
    parser.add_argument("--seed", type=int, default=72)
    parser.add_argument("--output", type=Path, required=True)
    args = parser.parse_args()
    fixture = generate(args.size, args.seed)
    validate(fixture)
    args.output.write_text(json.dumps(fixture, indent=2, ensure_ascii=False)+"\n")
    summary(fixture)
