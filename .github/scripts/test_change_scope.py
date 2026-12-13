import unittest

from change_scope import code_changed, scope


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


    def test_frontend_only_skips_the_backend_suite(self):
        self.assertEqual(scope(["frontend/src/shell/InfoPage.vue", "docs/DOMAIN_SPEC.md"]), "frontend")

    def test_backend_only_skips_the_frontend_suite(self):
        self.assertEqual(scope(["backend/src/main/java/web/A.java", "backend/pom.xml"]), "backend")

    def test_both_sides_or_shared_files_run_everything(self):
        self.assertEqual(scope(["frontend/src/a.ts", "backend/src/main/java/A.java"]), "code")
        self.assertEqual(scope(["frontend/src/a.ts", "docker/compose.yaml"]), "code")
        self.assertEqual(scope(["scripts/compose-smoke.sh"]), "code")
        self.assertEqual(scope([".github/workflows/ci.yml"]), "code")

    def test_docs_only(self):
        self.assertEqual(scope(["docs/UI_SPEC.md", "README.md"]), "docs")
        self.assertEqual(scope([]), "code")


if __name__ == "__main__":
    unittest.main()
