"""Validate a fixture before translating it to the local schema."""
from datetime import datetime, time
import re
from uuid import UUID
from zoneinfo import ZoneInfo

from catalog import CATALOG, NAMES, SCHOOLS


def require(condition, detail):
    if not condition:
        raise ValueError(detail)


def unique(values, field):
    items = list(values)
    require(len(items) == len(set(items)), f"Duplicate {field}")


def validate(data):
    unique((s["name"].strip().casefold() for s in CATALOG), "catalog name")
    unique((s["id"] for s in CATALOG), "catalog ID")
    profiles = data["profiles"]
    require(len(profiles) in (12, 120, 400), "Unexpected fixture size")
    for field in ("user_id", "username", "email"):
        unique((p[field] for p in profiles), field)
    users = {p["user_id"]: p for p in profiles}
    for p in profiles:
        require(str(UUID(p["user_id"])) == p["user_id"], "Noncanonical UUID")
        require(re.fullmatch(r"[A-Za-z0-9_.]{3,30}", p["username"]), "Invalid username")
        ZoneInfo(p["time_zone"])
        require(p["email"] == p["username"] + "@example.org" and p["school_name"] in SCHOOLS, "Invalid identity")
        require(p["account_status"] in ("active", "deactivated"), "Invalid account status")
        for role in ("teach", "learn"):
            unique(p[role], role)
            require(set(p[role]) <= NAMES.keys(), "Unknown skill")
        expected = (bool(p["teach"]), bool(p["learn"]))
        require(expected == {"both": (True, True), "teacher": (True, False),
                             "student": (False, True), None: (False, False)}[p["user_type"]], "Role mismatch")
        require(p["onboarding_completed"] == any(expected), "Invalid onboarding state")
        if p["onboarding_completed"]:
            require(p["first_name"] and p["last_name"] and p["grade_year"] and p["slots"], "Incomplete questionnaire")
        unique((slot[0] for slot in p["slots"]), "availability day")
        for day, start, end in p["slots"]:
            require(1 <= day <= 7 and time.fromisoformat(start) < time.fromisoformat(end), "Invalid availability")
    blocked = set()
    for a, b in data["blocked"]:
        pair = frozenset((a, b))
        require(len(pair) == 2 and pair <= users.keys() and pair not in blocked, "Invalid blocked pair")
        blocked.add(pair)
    active = set()
    requests = {}
    for r in data["requests"]:
        a, b = users[r["sender_id"]], users[r["receiver_id"]]
        pair = frozenset((a["user_id"], b["user_id"]))
        require(len(pair) == 2 and pair not in blocked and a["school_name"] == b["school_name"], "Ineligible pair")
        require(all(p["account_status"] == "active" and p["onboarding_completed"] for p in (a, b)), "Inactive match")
        skill = r["skill_id"]
        require(skill in a["learn"] and skill in b["teach"], "Incompatible request")
        require(r["status"] in ("accepted", "pending", "canceled", "declined"), "Unknown request status")
        if r["status"] in ("pending", "accepted"):
            require(pair not in active, "Duplicate active match")
            active.add(pair)
        require(r["request_id"] == len(requests)+1, "Expected sequential request identity")
        requests[r["request_id"]] = r
    sessions = {}
    for s in data["sessions"]:
        r = requests[s["match_request_id"]]
        require(s["session_id"] == len(sessions)+1 and r["status"] == "accepted", "Invalid session parent")
        require((s["teacher_id"], s["learner_id"]) == (r["receiver_id"], r["sender_id"]), "Wrong session roles")
        require(s["proposed_by"] in (s["teacher_id"], s["learner_id"]), "Invalid proposer")
        require(datetime.fromisoformat(s["scheduled_start"]) < datetime.fromisoformat(s["scheduled_end"]), "Invalid duration")
        require(s["mode"] in ("online", "in-person") and bool(s["meeting_url"] if s["mode"] == "online" else s["location"]),
                "Missing meeting details")
        sessions[s["session_id"]] = s
    unique(((r["session_id"], r["author_uid"]) for r in data["reviews"]), "session reviewer")
    for r in data["reviews"]:
        s = sessions[r["session_id"]]
        require(s["status"] == "accepted" and datetime.fromisoformat(r["created_at"]) >=
                datetime.fromisoformat(s["scheduled_end"]), "Session cannot be reviewed yet")
        require({r["target_uid"], r["author_uid"]} == {s["teacher_id"], s["learner_id"]}, "Invalid reviewer")
        role = "teacher" if r["target_uid"] == s["teacher_id"] else "student"
        require(r["review_type"] == role and 1 <= r["score"] <= 5, "Invalid rating")
