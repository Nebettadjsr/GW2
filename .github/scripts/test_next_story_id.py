import unittest

import next_story_id


class NextStoryIdTest(unittest.TestCase):
    def test_takes_highest_number_of_the_area_plus_one(self):
        titles = ["STORY-STATUS-002: a", "STORY-STATUS-004: b", "STORY-STATUS-001: c", "STORY-SYNC-011: d"]
        self.assertEqual(5, next_story_id.next_id(titles, "status"))

    def test_other_areas_and_prefix_lookalikes_do_not_count(self):
        titles = ["STORY-SYNC-011: a", "STORY-SYNCX-099: b", "Harness feedback from STORY-SYNC-050", "Draft: x"]
        self.assertEqual(12, next_story_id.next_id(titles, "SYNC"))

    def test_unknown_area_starts_at_one(self):
        self.assertEqual(1, next_story_id.next_id(["STORY-SYNC-011: a"], "NEWAREA"))

    def test_title_with_space_before_id_and_em_dash_is_counted(self):
        self.assertEqual(222, next_story_id.next_id([" STORY-LAUNCH-221 — Finish notices"], "LAUNCH"))


if __name__ == "__main__":
    unittest.main()
