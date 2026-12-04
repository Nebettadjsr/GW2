import unittest

import datetime as dt

from weekly_review_data import codex_title, in_window, is_codex, is_direction, older_than_a_day


class WeeklyReviewDataTest(unittest.TestCase):
    def test_codex_title_reads_priority_and_title(self):
        body = ("**<sub><sub>![P1 Badge](https://img.shields.io/badge/P1-orange)</sub></sub>  "
                "Update the browser gate's expected journey count**\n\nAdding a journey ...")
        self.assertEqual(codex_title(body), ("P1", "Update the browser gate's expected journey count"))

    def test_codex_title_without_badge(self):
        self.assertEqual(codex_title("Plain finding\nmore"), ("-", "Plain finding"))
        self.assertEqual(codex_title(""), ("-", ""))

    def test_direction_marker_must_start_the_comment(self):
        self.assertTrue(is_direction("<!-- gw2-supervisor-direction -->\nRework ..."))
        self.assertFalse(is_direction("See <!-- gw2-supervisor-direction --> later"))
        self.assertFalse(is_direction(None))

    def test_codex_login(self):
        self.assertTrue(is_codex("chatgpt-codex-connector[bot]"))
        self.assertFalse(is_codex("Nebettadjsr"))

    def test_in_window_compares_dates(self):
        self.assertTrue(in_window("2026-12-04T00:01:00Z", "2026-12-04"))
        self.assertTrue(in_window("2026-12-05T10:00:00Z", "2026-12-04"))
        self.assertFalse(in_window("2026-12-03T23:59:59Z", "2026-12-04"))
        self.assertFalse(in_window(None, "2026-12-04"))

    def test_older_than_a_day_uses_now_not_the_window(self):
        now = dt.datetime(2026, 12, 4, 12, 0, tzinfo=dt.timezone.utc)
        self.assertTrue(older_than_a_day("2026-12-03T11:59:00Z", now))
        self.assertFalse(older_than_a_day("2026-12-03T12:01:00Z", now))


if __name__ == "__main__":
    unittest.main()
