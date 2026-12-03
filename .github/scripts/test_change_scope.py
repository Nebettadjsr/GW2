import unittest

from change_scope import code_changed


class ChangeScopeTest(unittest.TestCase):
    def test_markdown_and_docs_only_is_not_code(self):
        self.assertFalse(code_changed(["agent/README.md", "docs/UI_SPEC.md", "docs/images/a.png", "AGENTS.md"]))

    def test_any_code_file_is_code(self):
        self.assertTrue(code_changed(["docs/UI_SPEC.md", "backend/src/test/java/craft/A.java"]))
        self.assertTrue(code_changed(["frontend/package.json"]))

    def test_github_markdown_is_code(self):
        self.assertTrue(code_changed([".github/prompts/coder.md"]))

    def test_empty_input_is_code(self):
        self.assertTrue(code_changed([]))
        self.assertTrue(code_changed(["", "  "]))


if __name__ == "__main__":
    unittest.main()
