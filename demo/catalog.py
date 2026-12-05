"""Canonical skills, categories, and supported demo schools."""
from collections import defaultdict
import json
from pathlib import Path

HERE = Path(__file__).resolve().parent
CATALOG = json.loads((HERE / "skill_catalog.json").read_text())
NAMES = {s["id"]: s["name"] for s in CATALOG}
GROUPS = defaultdict(list)
for skill in CATALOG:
    GROUPS[skill["category"]].append(skill["id"])

SCHOOLS = ["Illinois State University", "Illinois Wesleyan University", "Demo University"]
