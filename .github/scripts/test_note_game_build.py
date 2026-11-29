import unittest

from note_game_build import decide, issue_body, known_builds, parse_build


def issue(title, pull_request=False):
    item = {"title": title}
    if pull_request:
        item["pull_request"] = {}
    return item


class ParseBuildTest(unittest.TestCase):
    def test_accepts_only_a_positive_integer_id(self):
        self.assertEqual(210914, parse_build({"id": 210914}))
        for bad in (None, [], {}, {"id": "210914"}, {"id": 0}, {"id": -3}, {"id": True}, {"id": 1.5}):
            self.assertIsNone(parse_build(bad), bad)


class DecideTest(unittest.TestCase):
    def test_a_new_build_creates_an_issue_without_a_predecessor(self):
        self.assertEqual((True, None), decide(210914, []))

    def test_a_noted_build_is_not_noted_twice_open_or_closed(self):
        self.assertEqual((False, None), decide(210914, [issue("Game build 210914: read the patch notes")]))

    def test_the_newest_earlier_build_is_named(self):
        issues = [issue("Game build 210000: read the patch notes"), issue("Game build 210500: read the patch notes"),
                  issue("Game build 219999: read the patch notes")]
        self.assertEqual((True, 210500), decide(210914, issues))

    def test_pull_requests_and_other_titles_are_ignored(self):
        issues = [issue("Game build 210914: read the patch notes", pull_request=True), issue("Documentation drift: x"),
                  issue("Game build soon: x")]
        self.assertEqual(set(), known_builds(issues))
        self.assertEqual((True, None), decide(210914, issues))


class BodyTest(unittest.TestCase):
    def test_body_names_the_build_the_predecessor_and_the_task(self):
        text = issue_body(210914, 210500)
        self.assertIn("210914", text)
        self.assertIn("210500", text)
        self.assertIn("patch notes", text)
        self.assertNotIn("last build we noted", issue_body(210914, None))


if __name__ == "__main__":
    unittest.main()
