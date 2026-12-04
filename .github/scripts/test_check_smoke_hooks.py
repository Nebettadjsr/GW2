import unittest

from check_smoke_hooks import TEMPLATE_PREFIX, TEMPLATE_SUFFIX, hook_exists, parse_allowed, script_hooks


class CheckSmokeHooksTest(unittest.TestCase):
    def test_script_hooks_reads_quoted_unquoted_and_prefix_selectors(self):
        text = """page.click('[data-test="bank-slots"]'); q("[data-test='nav-bank']");
        q('[data-test=summary]'); q('[data-test^="nav-"]'); q(`[data-test="row-${id}"]`)"""
        self.assertEqual(script_hooks(text), {("", "bank-slots"), ("", "nav-bank"), ("", "summary"), ("^", "nav-")})

    def test_literal_and_template_hooks_exist(self):
        source = 'data-test="bank-slots" :data-test="`sync-trigger-${task}`" :data-test="`${props.testId}-list`"'
        prefixes = set(TEMPLATE_PREFIX.findall(source))
        suffixes = set(TEMPLATE_SUFFIX.findall(source))
        self.assertTrue(hook_exists("", "bank-slots", source, prefixes, suffixes))
        self.assertTrue(hook_exists("", "sync-trigger-ACCOUNT_SYNC", source, prefixes, suffixes))
        self.assertTrue(hook_exists("", "scope-selector-list", source, prefixes, suffixes))
        self.assertTrue(hook_exists("^", "bank-", source, prefixes, suffixes))

    def test_renamed_hook_is_missing(self):
        source = 'data-test="bank-slots-grid"'
        self.assertFalse(hook_exists("", "bank-slots", source, set(), set()))
        self.assertFalse(hook_exists("", "bank-reload", source, set(), set()))

    def test_allowlist_ignores_comments_and_blank_lines(self):
        text = "# header\n\nfrontend/scripts/a.mjs: [data-test=x]  # absent\n"
        self.assertEqual(parse_allowed(text), {"frontend/scripts/a.mjs: [data-test=x]"})


if __name__ == "__main__":
    unittest.main()
