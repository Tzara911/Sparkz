"""Run with python -m unittest discover -s demo."""
from collections import Counter
import json
import unittest
from unittest.mock import patch

from catalog import HERE, NAMES
from generate import generate, distribution_metrics
from load import catalog_sql
from validate import validate


class FixtureTests(unittest.TestCase):
    def test_published_artifacts_match_generator(self):
        self.assertEqual(json.loads((HERE / "presentation.json").read_text()), generate(120, 72))
        sql = HERE.parent / "src/main/resources/db/supabase-skill-catalog.sql"
        self.assertEqual(sql.read_text(), catalog_sql())

    def test_workflow_anchors_and_rankings_across_sizes(self):
        for size in [12, 120, 400]:
            for seed in [72, 2027]:
                with self.subTest(size=size, seed=seed):
                    data = generate(size, seed)
                    validate(data)
                    self.assertEqual(data, generate(size, seed))
                    users = data["profiles"]
                    presenter, reconnect, incoming, accepted, compatible = users[:5]
                    pairs = [(r["sender_id"], r["receiver_id"], r["status"]) for r in data["requests"]]
                    self.assertIn((presenter["user_id"], reconnect["user_id"], "canceled"), pairs)
                    self.assertIn((incoming["user_id"], presenter["user_id"], "pending"), pairs)
                    self.assertIn((presenter["user_id"], accepted["user_id"], "accepted"), pairs)
                    self.assertEqual(reconnect["teach"], compatible["teach"])
                    self.assertTrue(set(compatible["teach"]).intersection(presenter["learn"]))
                    for role in ("teach", "learn"):
                        counts = Counter(NAMES[s] for p in users if p["account_status"] == "active" for s in p[role])
                        self.assertGreater(len(counts), 10)
                        self.assertGreater(max(counts.values()), min(counts.values()))
                        self.assertLess(len(set(counts.values())), len(counts))


    def test_popular_skill_distribution_and_preserved_profiles(self):
        for size in (120, 400):
            for seed in (72, 2027):
                with self.subTest(size=size, seed=seed):
                    with patch("generate.redistribute_skills"):
                        before = generate(size, seed)

                    after = generate(size, seed)
                    validate(after)

                    old = distribution_metrics(before)
                    new = distribution_metrics(after)

                    self.assertAlmostEqual(
                        new["popular_percentage"], 70.0,
                        delta=0.5
                    )
                    self.assertGreater(
                        new["compatible_pairs"],
                        old["compatible_pairs"]
                    )
                    self.assertGreater(
                        new["learners_with_multiple_teachers"],
                        old["learners_with_multiple_teachers"]
                    )
                    self.assertGreater(
                        new["teachers_with_multiple_learners"],
                        old["teachers_with_multiple_learners"]
                    )
                    self.assertEqual(
                        new["skill_associations"],
                        old["skill_associations"]
                    )

                    for a, b in zip(
                        before["profiles"], after["profiles"]
                    ):
                        for key in a:
                            if key not in ("teach", "learn", "bio"):
                                self.assertEqual(a[key], b[key])

                        self.assertEqual(len(a["teach"]), len(b["teach"]))
                        self.assertEqual(len(a["learn"]), len(b["learn"]))

                    self.assertEqual(
                        before["profiles"][:10],
                        after["profiles"][:10]
                    )
                    self.assertEqual(
                        before["requests"][:3],
                        after["requests"][:3]
                    )

    def test_invalid_data_is_rejected_before_loading(self):
        data = generate(12, 72)
        data["profiles"][0]["teach"].append(data["profiles"][0]["teach"][0])
        with self.assertRaisesRegex(ValueError, "Duplicate teach"):
            validate(data)
        data = generate(12, 72)
        data["blocked"].append([data["requests"][0][k] for k in ("sender_id", "receiver_id")])
        with self.assertRaisesRegex(ValueError, "Ineligible pair"):
            validate(data)
        data = generate(12, 72)
        data["reviews"][0]["target_uid"] = data["reviews"][0]["author_uid"]
        with self.assertRaisesRegex(ValueError, "Invalid reviewer"):
            validate(data)
