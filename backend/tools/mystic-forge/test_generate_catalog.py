#!/usr/bin/env python3
"""Offline checks for generate_catalog.py (no network):  python3 backend/tools/mystic-forge/test_generate_catalog.py"""
import os, re, sys, tempfile, unittest
sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))
import generate_catalog as g

FACTS = {"promotionMeans": {}, "source": "s", "revision": 1}
g.pages_meta["retrievedUtc"] = "t"


def row(slots, forge=1, out=500, qty=1):
    printouts = {"Has mystic forge id": [forge], "Has output game id": [out], "Has output quantity": [qty],
                 "Has ingredient with id": [
                     {"Has ingredient index": {"item": [i]}, "Has ingredient quantity": {"item": [q]},
                      "Has ingredient id": {"item": [] if iid is None else [iid]}, "Has ingredient name": {"item": [{"fulltext": n}]}}
                     for i, (q, iid, n) in enumerate(slots, 1)]}
    return {"printouts": printouts}


def template(names, quantity=1):
    lines = ["{{Recipe", "|source = mystic forge"] + ["|ingredient%d = %s" % (i, n) for i, n in enumerate(names, 1)]
    return "\n".join(lines + ["|quantity = %d" % quantity, "}}"])


SLOTS = [(1, 11, "Glob of Ectoplasm"), (1, 12, "Obsidian Shard"), (1, 13, "A"), (1, 14, "B")]


class Aliases(unittest.TestCase):
    def setUp(self):
        g.ALIASES.clear()
        g.ALIASES.update(g.load_aliases(os.path.join(g.SRC, "verified-aliases.json")))

    def build(self, rows, templates):
        raw = {"query": {"results": rows}}
        entries = [t if isinstance(t, dict) else {"text": t, "sectionRandom": False} for t in templates]
        return g.build(raw, {"P": {"revision": 9, "templates": entries}}, FACTS, "a", "b")[0]

    def test_verified_redirect_alias_matches_its_source_template(self):
        tpl = template(["1 Globs of Ectoplasm", "1 Obsidian Shards", "1 A", "1 B"])
        self.assertEqual(self.build({"P": row(SLOTS)}, [tpl])["coverage"]["includedRecipes"], 1)

    def test_unverified_singular_or_fuzzy_wording_stays_unmatched(self):
        tpl = template(["1 Glob of Ectoplasmm", "1 Obsidian Shard", "1 A", "1 B"])
        cat = self.build({"P": row(SLOTS)}, [tpl])
        self.assertEqual(cat["coverage"]["includedRecipes"], 0)
        self.assertIn("no unique matching source template", cat["coverage"]["excludedByReason"])

    def test_alias_does_not_bypass_quantity_or_ambiguity_checks(self):
        wrong_qty = template(["2 Globs of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"])
        self.assertEqual(self.build({"P": row(SLOTS)}, [wrong_qty])["coverage"]["includedRecipes"], 0)
        a = template(["1 Globs of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"])
        b = template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"])  # alias and canonical both match
        cat = self.build({"P": row(SLOTS)}, [a, b])
        self.assertEqual(cat["coverage"]["includedRecipes"], 0)
        self.assertIn("ambiguous source templates", cat["coverage"]["excludedByReason"])

    def test_wrong_output_id_is_rejected(self):
        tpl = template(["1 Globs of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"]).replace("}}", "|output item id = 999\n}}")
        self.assertEqual(self.build({"P": row(SLOTS)}, [tpl])["coverage"]["includedRecipes"], 0)

    def test_alias_file_rejects_chains_and_identity(self):
        with tempfile.NamedTemporaryFile("w", suffix=".json", delete=False) as f:
            f.write('{"verifiedAliases": {"a": "b", "b": "c"}}')
        with self.assertRaises(SystemExit):
            g.load_aliases(f.name)
        os.unlink(f.name)


class Classification(unittest.TestCase):
    def setUp(self):
        g.ALIASES.clear()

    def build(self, tpl, section_random=False):
        entry = {"text": tpl, "sectionRandom": section_random}
        raw = {"query": {"results": {"P": row(SLOTS)}}}
        return g.build(raw, {"P": {"revision": 9, "templates": [entry]}}, FACTS, "a", "b")[0]["coverage"]

    PLAIN = template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"])

    def test_random_in_section_prose_next_to_a_fixed_template_is_unknown_quantity(self):
        cov = self.build(self.PLAIN, section_random=True)
        self.assertEqual(cov["includedRecipes"], 1)
        self.assertEqual(cov["unknownQuantity"], 1)
        self.assertEqual(cov["excludedByReason"], {})

    def test_fixed_template_without_section_randomness_is_included(self):
        self.assertEqual(self.build(self.PLAIN)["includedRecipes"], 1)

    def test_several_output_ids_is_a_random_item(self):
        tpl = self.PLAIN.replace("}}", "|output item id = 500, 501\n}}")
        cat = g.build({"query": {"results": {"P": row(SLOTS)}}},
                      {"P": {"revision": 9, "templates": [{"text": tpl, "sectionRandom": False}]}}, FACTS, "a", "b")[0]
        rec = cat["recipes"][0]
        self.assertEqual(rec["outputKind"], "RANDOM_ITEM")
        self.assertEqual(rec["outputs"], [{"itemId": 500}, {"itemId": 501}])
        self.assertEqual(rec["outputItemId"], 500)
        self.assertNotIn("yield", rec)
        cov = cat["coverage"]
        self.assertEqual((cov["randomItem"], cov["fixedOutput"], cov["excludedByReason"]), (1, 0, {}))

    def test_repeated_or_malformed_output_ids_stay_excluded(self):
        for ids in ("500, 500", "500, abc"):
            tpl = self.PLAIN.replace("}}", "|output item id = %s\n}}" % ids)
            self.assertEqual(self.build(tpl)["excludedByReason"],
                             {"random item output ids are not distinct positive numbers": 1}, ids)

    def cat(self, slots, tpl):
        return g.build({"query": {"results": {"P": row(slots)}}},
                       {"P": {"revision": 9, "templates": [{"text": tpl, "sectionRandom": False}]}}, FACTS, "a", "b")[0]

    def test_category_slots_are_recognised_and_repeated_names_add_up(self):
        slots = [(1, 11, "Glob of Ectoplasm"), (1, None, "Charm (ingredient)"), (1, None, "Charm (ingredient)"),
                 (1, None, "Exotic staff")]
        tpl = template(["1 Glob of Ectoplasm", "1 Charm (ingredient)", "1 Charm (ingredient)", "1 Exotic staff"])
        rec = self.cat(slots, tpl)["recipes"][0]
        self.assertEqual(rec["ingredients"], [[11, 1]])
        self.assertEqual(rec["categoryIngredients"], [
            {"name": "Charm (ingredient)", "count": 2, "wikiPage": "Charm (ingredient)"},
            {"name": "Exotic staff", "count": 1, "wikiPage": "Exotic staff"}])

    def test_unknown_id_less_name_stays_excluded(self):
        slots = [(1, 11, "Glob of Ectoplasm"), (1, None, "Ascended banana"), (1, 13, "A"), (1, 14, "B")]
        cat = self.cat(slots, template(["1 Glob of Ectoplasm", "1 Ascended banana", "1 A", "1 B"]))
        self.assertEqual(cat["coverage"]["excludedByReason"], {"ingredient slot missing index/quantity/id/name": 1})

    def test_three_charm_rows_become_one_random_recipe(self):
        slots = [(3, None, "Charm (ingredient)"), (1, 11, "A"), (1, 12, "B"), (1, 13, "C")]
        names = ["3 Charm (ingredient)", "1 A", "1 B", "1 C"]
        rows = {"P%d" % n: row(slots, forge=n, out=900 + n) for n in (5, 3, 4)}
        raw = {"query": {"results": rows}}
        pages = {k: {"revision": 9, "templates": [{"text": template(names), "sectionRandom": True}]} for k in rows}
        cat, _ = g.build(raw, pages, FACTS, "a", "b")
        self.assertEqual(len(cat["recipes"]), 1)
        rec = cat["recipes"][0]
        self.assertEqual((rec["forgeId"], rec["outputKind"]), (3, "RANDOM_ITEM"))
        self.assertEqual(rec["outputs"], [{"itemId": 903}, {"itemId": 904}, {"itemId": 905}])
        self.assertEqual(rec["categoryIngredients"], [{"name": "Charm (ingredient)", "count": 3, "wikiPage": "Charm (ingredient)"}])
        self.assertEqual(cat["coverage"]["excludedByReason"], {"same random recipe as forge id 3": 2})

    def test_ask_ingredient_is_matched_by_item_id(self):
        ask = "{{#ask:[[Has context::Item]][[Has game id::14]]|link=none}}"
        self.assertEqual(self.build(template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "1 " + ask]))
                         ["includedRecipes"], 1)

    def test_ask_ingredient_with_a_wrong_id_or_quantity_is_not_matched(self):
        for ask, n in (("[[Has game id::15]]", 1), ("[[Has game id::14]]", 2)):
            tpl = template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "%d {{#ask:[[Has context::Item]]%s|link=none}}" % (n, ask)])
            self.assertEqual(self.build(tpl)["excludedByReason"], {"no unique matching source template": 1})

    def test_section_randomness_is_computed_per_template_section(self):
        t = template(["1 A", "1 B", "1 C", "1 D"])
        text = ("== Fixed ==\nCombine them.\n" + t + "\n== Other ==\nA random reward.\n" + t + "\n"
                "== Same ==\nChance of a gift. " + t + "\n" + t + "\n<!-- random -->")
        flags = [e["sectionRandom"] for e in g.strip_templates(text)]
        self.assertEqual(flags, [False, True, True, True])

    def test_other_recipe_templates_text_is_not_section_prose(self):
        t = template(["1 A", "1 B", "1 C", "1 D"]).replace("}}", "|note = random\n}}")
        self.assertEqual([e["sectionRandom"] for e in g.strip_templates("== H ==\n" + t + "\n" + t)], [False, False])


class RandomQuantities(unittest.TestCase):
    """Random quantities are never dropped: midpoint mean, verified WIKI mean, or UNKNOWN_QUANTITY."""

    def setUp(self):
        g.ALIASES.clear()

    def build(self, tpl, section_random=False, out=500, facts=FACTS, slots=SLOTS):
        entry = {"text": tpl, "sectionRandom": section_random}
        raw = {"query": {"results": {"P": row(slots, out=out)}}}
        return g.build(raw, {"P": {"revision": 9, "templates": [entry]}}, facts, "a", "b")[0]

    def upper(self, up):
        return template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"]).replace("}}", "|upper quantity = %s\n}}" % up)

    def test_midpoint_mean_is_an_exact_decimal_string(self):
        self.assertEqual((g.midpoint(1, 7), g.midpoint(5, 12), g.midpoint(10, 40)), ("4", "8.5", "25"))
        cat = self.build(self.upper("7"))
        self.assertEqual(cat["recipes"][0]["yield"], {"mean": "4", "meanSource": "MIDPOINT", "min": 1, "max": 7})
        self.assertEqual(cat["schemaVersion"], 3)
        self.assertEqual(cat["coverage"]["expectedYieldByMeanSource"], {"MIDPOINT": 1})

    def test_verified_promotion_keeps_its_wiki_mean_and_category(self):
        names = ["250 Pile of Crystalline Dust".replace("250 Pile of Crystalline Dust", "250 X"), "1 Seed", "5 Pile of Crystalline Dust",
                 "5 Philosopher's Stone"]
        tpl = "\n".join(["{{Recipe", "|source = mystic forge", "|quantity = 10", "|upper quantity = 40"]
                         + ["|ingredient%d = %s" % (i, n) for i, n in enumerate(names, 1)] + ["}}"])
        slots = [(250, 21, "X"), (1, 22, "Seed"), (5, 23, "Pile of Crystalline Dust"), (5, 24, "Philosopher's Stone")]
        facts = {"promotionMeans": {"commonTierFiveToSix": "18.92"}, "source": "s", "revision": 1}
        entry = {"text": tpl, "sectionRandom": False}
        raw = {"query": {"results": {"Seed": row(slots, qty=10)}}}
        cat = g.build(raw, {"Seed": {"revision": 9, "templates": [entry]}}, facts, "a", "b")[0]
        self.assertEqual(cat["recipes"][0]["yield"], {"category": "commonTierFiveToSix", "mean": "18.92",
                                                      "meanSource": "WIKI", "min": 10, "max": 40})

    def test_row_without_numbers_is_included_as_unknown_quantity(self):
        cat = self.build(template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"]), section_random=True)
        self.assertEqual(cat["coverage"]["includedRecipes"], 1)
        rec = cat["recipes"][0]
        self.assertEqual(rec["outputKind"], "UNKNOWN_QUANTITY")
        self.assertEqual(rec["outputCount"], 1)
        self.assertNotIn("yield", rec)
        self.assertEqual(cat["coverage"]["unknownQuantity"], 1)

    def test_unparseable_upper_quantity_is_unknown_quantity(self):
        for up in ("16 (small chance of 50)", "1"):
            rec = self.build(self.upper(up))["recipes"][0]
            self.assertEqual(rec["outputKind"], "UNKNOWN_QUANTITY", up)
            self.assertNotIn("yield", rec)

    def test_mystic_clover_rows_stay_excluded_with_their_reason(self):
        cat = self.build(self.upper("7"), out=g.CLOVER_ID)
        self.assertEqual(cat["coverage"]["includedRecipes"], 0)
        self.assertEqual(cat["coverage"]["excludedByReason"], {"covered by the Mystic Clover reference": 1})

    def test_fixed_recipe_has_no_new_fields(self):
        rec = self.build(template(["1 Glob of Ectoplasm", "1 Obsidian Shard", "1 A", "1 B"]))["recipes"][0]
        self.assertNotIn("outputKind", rec)
        self.assertNotIn("yield", rec)


def page(title, content="x", **extra):
    p = {"title": title, "revisions": [{"revid": 1, "slots": {"main": {"*": content}}}]}
    p.update(extra)
    return p


class Batches(unittest.TestCase):
    def test_exact_coverage_with_explicit_normalization_and_redirect(self):
        resp = {"query": {"normalized": [{"from": "foo bar", "to": "Foo bar"}],
                          "redirects": [{"from": "Old", "to": "New"}],
                          "pages": {"1": page("Foo bar"), "2": page("New")}}}
        mapped = g.map_batch(["foo bar", "Old"], resp)
        self.assertEqual(mapped["foo bar"][0], "Foo bar")
        self.assertEqual(mapped["Old"][0], "New")

    def test_short_batch_missing_duplicate_or_unrequested_pages_fail(self):
        for pages in ({"1": page("A")},                                   # short: B absent
                      {"1": page("A"), "2": {"title": "B", "missing": ""}},
                      {"1": page("A"), "2": page("B"), "3": page("C")},   # unrequested
                      {"1": page("A"), "2": {"title": "B", "revisions": []}}):
            with self.assertRaises(ValueError):
                g.map_batch(["A", "B"], {"query": {"pages": pages}})
        with self.assertRaises(ValueError):
            g.map_batch(["A"], {"nope": 1})

    def test_capture_pages_aborts_before_any_result_on_a_short_batch(self):
        short = lambda params: {"query": {"pages": {"1": page("A")}}}
        with self.assertRaises(SystemExit):
            g.capture_pages(["A", "B"], fetch=short, pause=lambda s: None)
        ok = lambda params: {"query": {"pages": {"1": page("A", "{{recipe|a=1}}"), "2": page("B")}}}
        pages = g.capture_pages(["A", "B"], fetch=ok, pause=lambda s: None)
        self.assertEqual(sorted(pages), ["A", "B"])


INFUSION_PAGE = """Intro
<!-- {{Infusion craft table | ingredient1 = 1 Hidden}} -->
{{Infusion craft table
| name = Chak Infusion
| ingredient1 = 1 Chak Egg Sac
| ingredient2 = 5 Mystic Crystal
| {{Infusion craft table group
  | value = 10000
  | {{Infusion craft table row | ingredient = 1 Mighty 9 Agony Infusion | item id = 81825 | stat = Power }}
  | {{Infusion craft table row | ingredient = 1 Precise 9 Agony Infusion | item id = 81825 | stat = Precision }}
  }}
}}
{{Infusion craft table
| name = Second
| ingredient1 = 1 Second Item
}}
"""


class Infusion(unittest.TestCase):
    def test_tables_are_captured_balanced_complete_and_comment_stripped(self):
        tables = g.infusion_tables(INFUSION_PAGE)
        self.assertEqual(len(tables), 2)
        self.assertTrue(tables[0].startswith("{{Infusion craft table\n| name = Chak Infusion"))
        self.assertTrue(tables[0].endswith("}}\n}}"))
        self.assertEqual(tables[0].count("{{"), tables[0].count("}}"))
        self.assertEqual(tables[0].count("Infusion craft table row"), 2)
        self.assertNotIn("Hidden", "".join(tables))

    def test_unbalanced_table_aborts(self):
        with self.assertRaises(SystemExit):
            g.infusion_tables("{{Infusion craft table | name = x")

    def test_names_come_from_tables_and_plain_row_pages(self):
        pages = {"Chak Infusion": {"templates": [], "infusionTables": g.infusion_tables(INFUSION_PAGE)},
                 "Mini Gold Terrier Pup": {"templates": [{"text": "{{Recipe\n| ingredient1 = 15 Unidentified Dye\n}}"}]},
                 "Other": {"templates": [{"text": "{{recipe\n| ingredient1 = 1 Ignored\n}}"}]}}
        self.assertEqual(g.names_to_resolve(pages), sorted([
            "Chak Egg Sac", "Mystic Crystal", "Mighty 9 Agony Infusion", "Precise 9 Agony Infusion", "Second Item",
            "Mini Gold Terrier Pup", "Unidentified Dye"]))

    def test_name_resolution_keeps_only_non_empty_ids_and_all_ids(self):
        def entry(title, ids):
            return {"fulltext": title, "printouts": {"Has game id": ids}}
        seen = []
        def fetch(params):
            seen.append(params)
            return {"query": {"results": {
                "A": entry("A", [7]), "B": entry("B", []), "C": entry("C", [9, 3]), "unrequested-empty": entry("X", [])}}}
        got = g.resolve_names(["A", "B", "C", "D"], fetch=fetch, pause=lambda s: None)
        self.assertEqual(got, {"A": [7], "C": [3, 9]})
        self.assertEqual(len(seen), 1)
        self.assertIn("[[A]]||[[B]]||[[C]]||[[D]]", seen[0]["query"])

    def test_name_resolution_batches_and_rejects_malformed_responses(self):
        calls = []
        g.resolve_names(["n%d" % i for i in range(120)],
                        fetch=lambda p: calls.append(p) or {"query": {"results": {}}}, pause=lambda s: None)
        self.assertEqual(len(calls), -(-120 // g.NAME_BATCH))  # batches of NAME_BATCH (SMW limit)
        with self.assertRaises(SystemExit):
            g.resolve_names(["a"], fetch=lambda p: {}, pause=lambda s: None)


class InfusionBuild(unittest.TestCase):
    NAMES = {"Chak Egg Sac": [1], "Mystic Crystal": [2], "Glob of Coagulated Mists Essence": [3], "Mighty 9 Agony Infusion": [4],
             "Precise 9 Agony Infusion": [5], "Mystic Coin": [6], "Leaf Fossil": [7], "Twin": [8, 9],
             "Mini Gold Terrier Pup": [500], "Mini Silver Terrier Pup": [501], "Unidentified Dye": [502]}

    def setUp(self):
        g.ALIASES.clear()

    @staticmethod
    def table(name, ingredients, rows):
        body = "".join("{{Infusion craft table row | ingredient = %s | item id = %d | stat = S}}\n" % r for r in rows)
        head = "".join("| ingredient%d = %s\n" % (i, x) for i, x in enumerate(ingredients, 1))
        return "{{Infusion craft table\n| name = %s\n%s| {{Infusion craft table group\n| value = 1\n| %s}}\n}}" % (name, head, body)

    def build(self, pages, raw=None):
        raw = {"query": {"results": raw or {}}}
        return g.build(raw, pages, FACTS, "a", "b", self.NAMES)[0]

    def test_two_row_table_gives_two_recipes_with_outputs_and_ingredients(self):
        t = self.table("Chak Infusion", ["1 Chak Egg Sac", "5 Mystic Crystal", "1 Glob of Coagulated Mists Essence"],
                       [("1 Mighty 9 Agony Infusion", 10), ("1 Precise 9 Agony Infusion", 11)])
        cat = self.build({"Chak Infusion": {"revision": 7, "templates": [], "infusionTables": [t]}})
        self.assertEqual([(r["outputItemId"], r["outputCount"], r["ingredients"], r["revision"], r["page"]) for r in cat["recipes"]], [
            (10, 1, [[1, 1], [2, 5], [3, 1], [4, 1]], 7, "Chak Infusion#infusion table 1 row 1"),
            (11, 1, [[1, 1], [2, 5], [3, 1], [5, 1]], 7, "Chak Infusion#infusion table 1 row 2")])
        self.assertTrue(all("categoryIngredients" not in r and "outputKind" not in r for r in cat["recipes"]))

    def test_stat_change_table_has_a_same_name_ingredient(self):
        t = self.table("Chak Infusion", ["1 Chak Infusion", "5 Mystic Coin", "1 Leaf Fossil"], [("150 Leaf Fossil", 10)])
        rec = self.build({"P": {"revision": 7, "templates": [], "infusionTables": [t]}})["recipes"][0]
        self.assertEqual(rec["categoryIngredients"], [{"name": "Chak Infusion", "count": 1, "wikiPage": "Chak Infusion", "rule": "SAME_NAME"}])
        self.assertEqual(rec["ingredients"], [[6, 5], [7, 151]])

    def test_ambiguous_or_unresolved_names_exclude_only_that_row(self):
        t = self.table("T", ["1 Chak Egg Sac", "1 Mystic Crystal", "1 Leaf Fossil"],
                       [("1 Twin", 10), ("1 Nowhere", 11), ("1 Mighty 9 Agony Infusion", 12)])
        cat = self.build({"P": {"revision": 7, "templates": [], "infusionTables": [t]}})
        self.assertEqual([r["outputItemId"] for r in cat["recipes"]], [12])
        self.assertEqual(cat["coverage"]["excludedByReason"], {"infusion ingredient name is unresolved or ambiguous": 2})

    def test_verified_alias_is_used_for_the_lookup(self):
        g.ALIASES["mystic coins"] = "mystic coin"
        t = self.table("T", ["1 Chak Egg Sac", "5 Mystic Coins", "1 Leaf Fossil"], [("1 Leaf Fossil", 10)])
        self.assertEqual(len(self.build({"P": {"revision": 7, "templates": [], "infusionTables": [t]}})["recipes"]), 1)

    def test_synthetic_ids_are_stable_unique_and_clear_of_reserved_ranges(self):
        t = self.table("T", ["1 Chak Egg Sac", "1 Mystic Crystal", "1 Leaf Fossil"], [("1 Mighty 9 Agony Infusion", 10)])
        pages = {"P": {"revision": 7, "templates": [], "infusionTables": [t, t.replace("name = T", "name = U")]}}
        ids = [r["forgeId"] for r in self.build(pages)["recipes"]]
        self.assertEqual(ids, [1200000010, 1201000010])
        self.assertEqual(ids, [r["forgeId"] for r in self.build(pages)["recipes"]])
        self.assertTrue(all(i > 1_100_000_000 + 1_000_000 and i < 2**31 for i in ids))

    def test_clashing_synthetic_id_excludes_every_copy(self):
        t = self.table("T", ["1 Chak Egg Sac", "1 Mystic Crystal", "1 Leaf Fossil"], [("1 Mighty 9 Agony Infusion", 10)] * 2)
        cat = self.build({"P": {"revision": 7, "templates": [], "infusionTables": [t]}})
        self.assertEqual(cat["recipes"], [])
        self.assertEqual(cat["coverage"]["excludedByReason"], {"duplicate wiki forge id": 2})

    def test_smw_ct_rows_are_replaced_not_double_counted(self):
        t = self.table("T", ["1 Chak Egg Sac", "1 Mystic Crystal", "1 Leaf Fossil"], [("1 Mighty 9 Agony Infusion", 10)])
        ct = {"printouts": {"Has mystic forge id": [], "Has output game id": [], "Has output quantity": [1], "Has ingredient with id": []}}
        cat = self.build({"P": {"revision": 7, "templates": [], "infusionTables": [t]}}, {"P#recipe ct1": ct})
        self.assertEqual(cat["coverage"]["includedRecipes"], 1)
        self.assertEqual((cat["coverage"]["excludedRows"], cat["coverage"]["rowsMissingNewFields"]), (0, 0))

    def plain(self, page, out_names):
        slots = [(1, 502 + i, n) for i, n in enumerate(out_names)]
        raw = {page + "#recipe1": row(slots)}
        raw[page + "#recipe1"]["printouts"]["Has mystic forge id"] = []
        raw[page + "#recipe1"]["printouts"]["Has output game id"] = []
        tpl = template(["1 %s" % n for _, _, n in slots])
        return self.build({page: {"revision": 3, "templates": [{"text": tpl, "sectionRandom": False}]}}, raw)

    def test_plain_terrier_row_takes_the_page_item_id_and_smw_ingredients(self):
        cat = self.plain("Mini Gold Terrier Pup", ["Mini Silver Terrier Pup", "A", "B", "C"])
        self.assertEqual([(r["outputItemId"], r["forgeId"], r["ingredients"]) for r in cat["recipes"]],
                         [(500, 1202000500, [[502, 1], [503, 1], [504, 1], [505, 1]])])

    def test_plain_row_page_without_a_single_id_stays_excluded(self):
        cat = self.plain("Jormag Left Eye Infusion", ["A", "B", "C", "D"])
        self.assertEqual(cat["coverage"]["excludedByReason"], {"plain row page has no single resolved item id": 1})

    def test_generic_pages_stay_excluded_with_their_reason(self):
        raw = {"Ring#recipe1": {"printouts": {"Has mystic forge id": [], "Has output game id": [], "Has ingredient with id": []}}}
        cat = self.build({}, raw)
        self.assertEqual(cat["coverage"]["excludedByReason"], {"generic wiki page, no single output": 1})


class Items(unittest.TestCase):
    RECIPES = [{"outputItemId": 5, "ingredients": [[6, 1], [1_200_000_007, 1]], "outputs": [{"itemId": 8}, {"itemId": 5}]}]

    def test_used_ids_cover_outputs_ingredients_possible_outputs_and_vendors_but_not_synthetic_ids(self):
        ids = g.used_item_ids(self.RECIPES, {"vendors": [{"itemId": 9}]})
        self.assertTrue({5, 6, 8, 9, 19675, 89103} <= set(ids))
        self.assertNotIn(1_200_000_007, ids)

    def test_api_items_come_first_and_unknown_ids_fall_back_to_the_wiki_with_null_fields(self):
        api = lambda ids: [{"id": 5, "name": "A", "icon": "u", "rarity": "Rare", "type": "Weapon", "details": {"type": "Axe", "weight_class": "Heavy"}}]
        wiki = lambda params: {"query": {"results": {}}}  # the wiki does not know id 6 either
        items = g.capture_items([5, 6], api, wiki, lambda s: None)
        self.assertEqual(items["5"], {"name": "A", "icon": "u", "rarity": "Rare", "type": "Weapon", "subtype": "Axe", "weightClass": "Heavy", "level": None, "stats": None, "source": "API"})
        self.assertEqual(items["6"], {"name": None, "icon": None, "rarity": None, "type": None, "subtype": None, "weightClass": None, "level": None, "stats": None, "source": "WIKI"})

    def test_api_item_captures_level_and_infix_stats_without_agony_resistance(self):
        entry = {"id": 5, "name": "A", "level": 80, "details": {"infix_upgrade": {"attributes": [
            {"attribute": "Precision", "modifier": 1}, {"attribute": "AgonyResistance", "modifier": 5}, {"attribute": "Healing", "modifier": 2}]}}}
        item = g.api_item(entry)
        self.assertEqual((item["level"], item["stats"]), (80, ["Precision", "Healing"]))

    def test_wiki_item_reads_name_rarity_and_resolves_the_icon_url(self):
        def wiki(p):
            if p["action"] == "ask":
                return {"query": {"results": {"Page#itemct7": {"printouts": {"Has canonical name": ["Page (Stat)"]}}}}}
            if p.get("prop") == "revisions":
                return {"query": {"pages": {"1": {"revisions": [{"slots": {"main": {"*": "{{Infobox\n| rarity = exotic\n| image = Pic.png\n}}\n\ntext"}}}]}}}}
            self.assertEqual(p["titles"], "File:Pic.png")
            return {"query": {"pages": {"2": {"imageinfo": [{"url": "https://w/Pic.png"}]}}}}
        self.assertEqual(g.wiki_item(7, wiki), {"name": "Page (Stat)", "icon": "https://w/Pic.png", "rarity": "Exotic",
                                               "type": None, "subtype": None, "weightClass": None, "level": None, "stats": None, "source": "WIKI"})

    def test_item_table_requires_an_entry_for_every_used_id_and_is_written_into_the_catalog(self):
        entry = {"name": "n", "icon": None, "rarity": None, "type": None, "subtype": None, "weightClass": None, "level": None, "stats": None, "source": "WIKI"}
        every = {str(i): entry for i in g.used_item_ids(self.RECIPES, {})}
        self.assertEqual(set(g.item_table(self.RECIPES, {}, {"items": every})), set(every))
        del every["6"]
        with self.assertRaises(SystemExit):
            g.item_table(self.RECIPES, {}, {"items": every})

    def test_committed_catalogue_has_an_item_for_every_used_id_and_the_two_wiki_infusions_keep_their_recipes(self):
        import json
        cat = json.load(open(g.OUT))
        facts = json.load(open(os.path.join(g.SRC, "verified-facts.json")))
        for i in g.used_item_ids(cat["recipes"], facts):
            self.assertIn(str(i), cat["items"])
        for i in ("106941", "106949"):
            self.assertEqual(cat["items"][i]["source"], "WIKI")
            self.assertTrue(any(r["outputItemId"] == int(i) for r in cat["recipes"]))


class Acquisition(unittest.TestCase):
    """Small captured sample (fixtures/acquisition-sample.json, same format as source/acquisition-pages.json.gz): the Acquisition
    sections of Spark of Sentience (achievement), Eldritch Scroll (vendor), Bolt of Silk (crafting) and Piece of Candy Corn (none of
    them), plus the achievement/prerequisite/collection pages they link to."""

    def setUp(self):
        import json
        with open(os.path.join(g.HERE, "fixtures", "acquisition-sample.json"), encoding="utf-8") as f:
            self.snap = json.load(f)

    def classify(self, key, ids_by_name=None):
        e = self.snap["items"][key]
        return g.classify_acquisition(e["title"].replace("_", " "), e["html"], self.snap["linked"], ids_by_name or {})

    def test_spark_of_sentience_is_an_achievement_with_requirement_and_prerequisite(self):
        (entry,) = self.classify("1", {"Xunlai Electrum Ingot": 77})
        self.assertEqual((entry["kind"], entry["name"]), ("ACHIEVEMENT", "Aurora II: Empowering"))
        self.assertEqual(entry["link"], "https://wiki.guildwars2.com/wiki/Aurora_II:_Empowering")
        self.assertTrue(entry["icon"].endswith("/images/4/4e/Chest_icon.png"))
        self.assertEqual(entry["category"]["name"], "Legendary Trinkets")
        self.assertTrue(entry["category"]["link"].startswith("https://wiki.guildwars2.com/wiki/Legendary_Trinkets"))
        self.assertEqual(entry["requirements"], [{
            "itemId": 77, "name": "Xunlai Electrum Ingot", "count": 21,
            "link": "https://wiki.guildwars2.com/wiki/Xunlai_Electrum_Ingot",
            "icon": "https://wiki.guildwars2.com/images/b/bf/Xunlai_Electrum_Ingot.png"}])
        self.assertEqual(entry["prerequisite"]["name"], "Aurora: Awakening")
        self.assertEqual(entry["prerequisite"]["link"], "https://wiki.guildwars2.com/wiki/Aurora:_Awakening")
        self.assertTrue(entry["prerequisite"]["icon"])
        self.assertEqual((entry["cost"], entry["disciplines"], entry["level"]), ([], [], None))

    def test_requirements_come_only_from_collection_items_when_linked_metadata_is_empty(self):
        (entry,) = g.classify_acquisition("Spark of Sentience", self.snap["items"]["1"]["html"], {}, {})
        names = [r["name"] for r in entry["requirements"]]
        self.assertEqual(len(names), 21)
        self.assertEqual(len(set(names)), 21)
        self.assertNotIn("Achievement points", names)
        self.assertTrue(all(r["count"] == 1 for r in entry["requirements"]))

    def test_only_a_missing_page_becomes_empty_html_any_other_wiki_error_aborts(self):
        self.assertEqual(g.parse_page("X", lambda p: {"error": {"code": "missingtitle"}}), "")
        for answer in ({"error": {"code": "internal_api_error_DBQueryError"}}, {}, {"parse": {}}, None):
            with self.assertRaises(SystemExit):
                g.parse_page("X", lambda p, a=answer: a)

    def test_vendor_rows_give_cost_with_count_name_link_and_icon(self):
        entries = self.classify("2")
        self.assertEqual({e["kind"] for e in entries}, {"VENDOR"})
        self.assertEqual(entries[0]["name"], "Miyani")
        self.assertEqual(entries[0]["cost"], [{"count": 50, "name": "Spirit Shard", "link": "https://wiki.guildwars2.com/wiki/Spirit_Shard",
                                               "icon": "https://wiki.guildwars2.com/images/6/63/Spirit_Shard.png"}])

    def vendors(self, key):
        return [e for e in self.classify(key) if e["kind"] == "VENDOR"]

    def test_vendor_and_cost_are_read_by_column_header_not_first_and_last_cell(self):
        (entry,) = self.classify("73381")
        self.assertEqual((entry["kind"], entry["name"]), ("VENDOR", "INFUZ-5959"))
        self.assertEqual([(c["count"], c["name"]) for c in entry["cost"]], [(24, "Silver coin")])

    def test_item_level_first_table_with_attribute_rows_names_the_real_vendor_and_karma_cost(self):
        entries = [e for e in self.vendors("23043") if e["name"] != "Merchant"]
        self.assertEqual(entries[0]["name"], "Cin Fursarai")
        self.assertEqual([(c["count"], c["name"]) for c in entries[0]["cost"]], [(5600, "Karma")])
        self.assertGreater(len(entries), 1)  # the <tr class=""> rows after the first one are read too

    def test_vendor_with_an_image_only_anchor_is_named_by_the_anchor_title_never_by_the_currency(self):
        html = self.snap["items"]["95197"]["html"]
        image_only = re.sub(r'</span> <a href="[^"]*" title="Black Lion Chest Merchant">Black Lion Chest Merchant</a>', "</span>", html)
        self.assertNotEqual(image_only, html)
        for page in (html, image_only):
            (entry,) = g.classify_acquisition("Mini Red Shiba Inu", page, {}, {})
            self.assertEqual((entry["kind"], entry["name"]), ("VENDOR", "Black Lion Chest Merchant"))
            self.assertEqual([c["name"] for c in entry["cost"]], ["Black Lion Statuette"])

    def test_prose_merchant_line_is_a_merchant_vendor_entry_with_coin_parts_ordered_first(self):
        first = self.vendors("23043")[0]
        self.assertEqual((first["name"], first["link"]), ("Merchant", "https://wiki.guildwars2.com/wiki/Merchant"))
        self.assertEqual([(c["count"], c["name"]) for c in first["cost"]], [(15, "Silver coin"), (36, "Copper coin")])

    def test_prose_without_a_merchant_link_or_price_is_ignored(self):
        for li in ('<li>Any <a href="/wiki/Merchant" title="Merchant">merchant</a></li>',
                   '<li><a href="/wiki/Zephyrite_merchant" title="Zephyrite merchant">Zephyrite merchants</a> for <span class="price">8</span></li>'):
            (entry,) = g.classify_acquisition("X", '<h2 id="Acquisition">Acquisition</h2></div>\n<ul>%s</ul>' % li, {}, {})
            self.assertEqual(entry["kind"], "OTHER")

    def test_self_exchange_gray_and_cost_less_tables_give_no_vendor(self):
        coin = '<a href="/wiki/Coin" title="Silver coin"><img src="/images/3/3c/Silver_coin.png"></a>'
        chest = '<a href="/wiki/Skirmish_Chest" title="Skirmish Chest"><img src="/images/a/a1/Skirmish_Chest.png"></a>'
        head = '<h2 id="Acquisition">Acquisition</h2></div>\n<table class="npc sortable table"><tr><th>Vendor</th><th>Cost</th></tr>'
        rows = ('<tr><td><a href="/wiki/Skirmish_Chest#vendor1" title="Skirmish Chest">Skirmish Chest</a></td><td>1 %s</td></tr>' % chest
                + '<tr class="gray"><td><a href="/wiki/Gone" title="Gone">Gone</a></td><td>1 %s</td></tr>' % coin)
        (entry,) = g.classify_acquisition("X", head + rows + "</table>", {}, {})
        self.assertEqual(entry["kind"], "OTHER")
        costless = head.replace("<th>Cost</th>", "<th>Notes</th>") + '<tr><td><a href="/wiki/A" title="A">A</a></td><td>1 %s</td></tr></table>' % coin
        (entry,) = g.classify_acquisition("X", costless, {}, {})
        self.assertEqual(entry["kind"], "OTHER")

    def test_recipe_box_gives_disciplines_with_icons_and_level(self):
        (entry,) = self.classify("3")
        self.assertEqual(entry["kind"], "CRAFTING")
        self.assertEqual([d["name"] for d in entry["disciplines"]], ["Armorsmith", "Leatherworker", "Scribe", "Tailor"])
        self.assertTrue(all(d["icon"].startswith("https://wiki.guildwars2.com/images/") for d in entry["disciplines"]))
        self.assertEqual(entry["level"], 300)

    def test_unclassifiable_page_or_missing_section_is_one_other_entry_with_the_wiki_link_only(self):
        for html in (self.snap["items"]["4"]["html"], ""):
            (entry,) = g.classify_acquisition("Piece of Candy Corn", html, {}, {})
            self.assertEqual((entry["kind"], entry["link"]), ("OTHER", "https://wiki.guildwars2.com/wiki/Piece_of_Candy_Corn"))
            self.assertEqual((entry["requirements"], entry["cost"], entry["prerequisite"]), ([], [], None))

    def test_icon_urls_are_direct_file_urls(self):
        self.assertEqual(g.icon_url("/images/thumb/6/63/Spirit_Shard.png/20px-Spirit_Shard.png"), "https://wiki.guildwars2.com/images/6/63/Spirit_Shard.png")
        self.assertEqual(g.icon_url("/images/a/a4/Spark_of_Sentience.png"), "https://wiki.guildwars2.com/images/a/a4/Spark_of_Sentience.png")
        self.assertIsNone(g.icon_url("/skins/x.gif"))

    RECIPES = [{"outputItemId": 5, "ingredients": [[1, 1], [2, 1], [5, 1]], "outputs": [{"itemId": 8}]},
               {"outputItemId": 9, "ingredients": [[8, 1], [3, 1], [4, 1]]}]

    def catalogue(self):
        names = {"1": "Spark of Sentience", "2": "Eldritch Scroll", "3": "Bolt of Silk", "4": "Piece of Candy Corn", "5": "Out", "8": "Alt", "9": "Out2"}
        return {"recipes": self.RECIPES, "items": {k: {"name": v} for k, v in names.items()}}

    def test_only_ingredients_that_no_catalogue_recipe_produces_get_entries(self):
        self.assertEqual(g.acquisition_ids(self.RECIPES), [1, 2, 3, 4])
        cat = self.catalogue()
        found = g.apply_acquisition(cat, self.snap)
        self.assertEqual(sorted(found), ["1", "2", "3", "4"])
        self.assertEqual(cat["items"]["1"]["acquisition"][0]["kind"], "ACHIEVEMENT")
        self.assertNotIn("acquisition", cat["items"]["5"])
        self.assertNotIn("acquisition", cat["items"]["8"])
        self.assertEqual(cat["recipes"], self.RECIPES)  # display only: recipes and quantities are untouched

    def test_snapshot_without_an_ingredient_aborts(self):
        del self.snap["items"]["3"]
        with self.assertRaises(SystemExit):
            g.apply_acquisition(self.catalogue(), self.snap)

    def test_report_counts_each_kind_and_lists_every_other_item(self):
        cat = self.catalogue()
        report = g.acquisition_report(g.apply_acquisition(cat, self.snap), cat)
        self.assertIn("ACHIEVEMENT 1, VENDOR 4, CRAFTING 1, OTHER 1", report)
        self.assertIn("OTHER items (1):", report)
        self.assertIn("Piece of Candy Corn  https://wiki.guildwars2.com/wiki/Piece_of_Candy_Corn", report)

    def test_without_a_snapshot_the_catalogue_has_no_acquisition_fields_and_check_input_is_unchanged(self):
        import json
        with open(os.path.join(g.SRC, "verified-facts.json"), encoding="utf-8") as f, open(g.OUT, encoding="utf-8") as c:
            facts, catalogue = json.load(f), json.load(c)
        if not os.path.exists(os.path.join(g.SRC, g.ACQ_FILE)):
            self.assertIsNone(g.load_acquisition(facts))
            self.assertFalse(any("acquisition" in v for v in catalogue["items"].values()))

    def test_snapshot_pin_is_enforced(self):
        import json
        facts = {"capture": {}}
        old = g.SRC
        with tempfile.TemporaryDirectory() as d:
            g.SRC = d
            try:
                self.assertIsNone(g.load_acquisition(facts))
                facts["capture"]["acquisitionPagesSha256"] = "0" * 64
                with self.assertRaises(SystemExit):  # pinned but missing
                    g.load_acquisition(facts)
                with open(os.path.join(d, g.ACQ_FILE), "wb") as f:
                    f.write(g.gzip.compress(json.dumps(self.snap).encode()))
                with self.assertRaises(SystemExit):  # wrong hash
                    g.load_acquisition(facts)
                facts["capture"]["acquisitionPagesSha256"] = g.sha256(os.path.join(d, g.ACQ_FILE))
                self.assertEqual(g.load_acquisition(facts)["items"].keys(), self.snap["items"].keys())
            finally:
                g.SRC = old

    def test_capture_fetches_item_pages_then_the_achievement_prerequisite_and_collection_pages(self):
        pages = {"Spark_of_Sentience": "<p>x</p>" + self.snap["items"]["1"]["html"], "Aurora II: Empowering": "x",
                 "Aurora: Awakening": "x", "Xunlai Electrum Ingot": '<a class="infobox-icon"> <img src="/images/b/bf/X.png">'}
        asked = []

        def fetch(params):
            asked.append(params["page"])
            if params["page"] == "Aurora II: Empowering":
                return {"parse": {"text": {"*": self.snap["linked"]["Aurora II: Empowering"]["collection"]}}}
            return {"parse": {"text": {"*": pages[params["page"]]}}} if params["page"] in pages else {"error": {"code": "missingtitle"}}

        snap = g.capture_acquisition([(1, "Spark_of_Sentience")], fetch=fetch, pause=lambda s: None)
        self.assertEqual(asked[0], "Spark_of_Sentience")
        self.assertIn("Aurora: Awakening", snap["linked"])
        self.assertIn("Xunlai Electrum Ingot", snap["linked"])  # named by the achievement's collection note
        self.assertEqual(snap["items"]["1"]["title"], "Spark_of_Sentience")


class VerifiedAcquisition(unittest.TestCase):
    def catalogue(self):
        other = lambda: {"acquisition": [{"kind": "OTHER", "name": "x", "link": None}]}
        return {"items": {"1": {"name": "A", **other()}, "2": {"name": "B", **other()},
                          "3": {"name": "C", "acquisition": [{"kind": "VENDOR"}]}}}

    def entry(self, i, discontinued=False):
        return {"itemId": i, "name": "n", "note": "text %d" % i, "discontinued": discontinued}

    def test_note_and_discontinued_are_set_on_the_other_entry(self):
        cat = self.catalogue()
        self.assertEqual(g.apply_verified_acquisition(cat, [self.entry(1), self.entry(2, True)]), (2, 1, []))
        self.assertEqual(cat["items"]["1"]["acquisition"][0], {"kind": "OTHER", "name": "x", "link": None, "note": "text 1"})
        self.assertIs(cat["items"]["2"]["acquisition"][0]["discontinued"], True)

    def test_item_without_other_entry_is_superseded_and_untouched(self):
        cat = self.catalogue()
        self.assertEqual(g.apply_verified_acquisition(cat, [self.entry(3)]), (0, 0, [3]))
        self.assertEqual(cat["items"]["3"]["acquisition"], [{"kind": "VENDOR"}])

    def test_unknown_item_aborts(self):
        with self.assertRaises(SystemExit):
            g.apply_verified_acquisition(self.catalogue(), [self.entry(99)])


class Corrections(unittest.TestCase):
    """verified-corrections.json actions on small recipe lists (STORY-CRAFT-451)."""

    @staticmethod
    def recipe(page, forge, out=500, count=1, **extra):
        return dict({"forgeId": forge, "page": page, "revision": 7, "outputItemId": out, "outputCount": count,
                     "ingredients": [[11, 1], [12, 2]]}, **extra)

    def apply(self, recipes, *corrections, pages=None):
        excluded, exreasons = g.Counter(), []
        for c in corrections:
            c.setdefault("source", {"page": "x", "revision": 7, "quote": "q"})
        out = g.apply_corrections(recipes, list(corrections), excluded, exreasons, pages or {})
        return {r["page"]: r for r in out}, excluded, exreasons

    def test_fixed_clears_output_kind_and_yield(self):
        r = self.recipe("A#recipe1", 1, outputKind=g.UNKNOWN)
        out, _, _ = self.apply([r], {"action": "fixed", "page": "A#recipe1", "outputCount": 11})
        self.assertNotIn("outputKind", out["A#recipe1"])
        self.assertEqual(out["A#recipe1"]["outputCount"], 11)

    def test_amounts_with_chances_use_the_true_mean(self):
        r = self.recipe("Obsidian Shard#recipe1", 1, outputKind=g.UNKNOWN)
        amounts = [{"count": 3, "chance": "0.85"}, {"count": 5, "chance": "0.12"}, {"count": 15, "chance": "0.03"}]
        out, _, _ = self.apply([r], {"action": "amounts", "page": r["page"], "amounts": amounts})
        y = out[r["page"]]["yield"]
        self.assertEqual((y["mean"], y["meanSource"], y["min"], y["max"]), ("3.60", "DISCRETE", 3, 15))
        self.assertEqual(out[r["page"]]["outputCount"], 3)
        self.assertNotIn("outputKind", out[r["page"]])

    def test_amounts_without_chances_use_the_first_non_rare_count(self):
        r = self.recipe("Gem#recipe26", 1, count=17)
        amounts = [{"count": 10}, {"count": 25, "rare": True}]
        y = self.apply([r], {"action": "amounts", "page": r["page"], "amounts": amounts})[0][r["page"]]["yield"]
        self.assertEqual((y["mean"], y["meanSource"], y["min"], y["max"]), ("10", "DISCRETE", 10, 25))

    def test_typical_amount_is_typical_with_min_equal_max(self):
        r = self.recipe("Halloween#recipe3", 1, outputKind=g.UNKNOWN)
        y = self.apply([r], {"action": "amounts", "page": r["page"], "amounts": [{"count": 45, "approximate": True}]})[0][r["page"]]["yield"]
        self.assertEqual((y["mean"], y["meanSource"], y["min"], y["max"]), ("45", "TYPICAL", 45, 45))

    def test_random_merge_keeps_one_recipe_with_ordered_outputs_and_counts_the_others(self):
        recipes = [self.recipe("K#recipe1", 1, out=21), self.recipe("K#recipe2", 2, out=22), self.recipe("K#recipe3", 3, out=23)]
        out, excluded, exreasons = self.apply(recipes, {"action": "randomMerge", "pages": ["K#recipe1", "K#recipe2", "K#recipe3"],
                                                        "keep": "K#recipe1", "outputs": [23, 21, 22]})
        self.assertEqual(list(out), ["K#recipe1"])
        self.assertEqual(out["K#recipe1"]["outputKind"], g.RANDOM_ITEM)
        self.assertEqual([o["itemId"] for o in out["K#recipe1"]["outputs"]], [23, 21, 22])
        self.assertEqual(excluded["merged into K#recipe1"], 2)
        self.assertEqual(len(exreasons), 2)

    def test_random_merge_fails_when_the_kept_output_is_not_listed(self):
        recipes = [self.recipe("K#recipe1", 1, out=21), self.recipe("K#recipe2", 2, out=22)]
        with self.assertRaises(SystemExit):
            self.apply(recipes, {"action": "randomMerge", "pages": ["K#recipe1", "K#recipe2"], "keep": "K#recipe1", "outputs": [22, 23]})

    def test_stat_pairs_gives_one_recipe_per_pair_with_input_and_output(self):
        r = self.recipe("Cap#recipe1", 1, out=30, outputKind=g.RANDOM_ITEM, outputs=[{"itemId": 30}, {"itemId": 31}])
        r["ingredients"] = [[40, 1], [12, 2]]
        pairs = [{"input": 40 + i, "output": 30 + i, "label": "L%d" % i, "forgeId": 100 + i} for i in range(4)]
        out, _, _ = self.apply([r], {"action": "statPairs", "page": "Cap#recipe1", "statIngredient": 40, "pairs": pairs})
        self.assertEqual(len(out), 4)
        new = out["Cap#recipe1 (L2)"]
        self.assertEqual((new["forgeId"], new["outputItemId"], new["revision"]), (102, 32, 7))
        self.assertEqual(new["ingredients"], [[42, 1], [12, 2]])
        self.assertNotIn("outputs", new)
        self.assertNotIn("outputKind", new)

    def test_add_creates_a_fixed_recipe_with_the_revision_of_the_named_recipe(self):
        r = self.recipe("N#recipe1", 1)
        out, _, _ = self.apply([r], {"action": "add", "page": "N#recipe5", "revisionOf": "N#recipe1", "forgeId": 9,
                                     "outputItemId": 77, "outputCount": 1, "ingredients": [[1, 1], [2, 1]]})
        self.assertEqual(out["N#recipe5"], {"forgeId": 9, "page": "N#recipe5", "revision": 7, "outputItemId": 77,
                                            "outputCount": 1, "ingredients": [[1, 1], [2, 1]]})

    def test_unknown_page_fails_the_run(self):
        with self.assertRaises(SystemExit):
            self.apply([self.recipe("A#recipe1", 1)], {"action": "fixed", "page": "Nope#recipe1", "outputCount": 2})

    def test_changed_revision_is_applied_and_listed(self):
        g.changed_since_verification.clear()
        r = self.recipe("A#recipe1", 1)
        out, _, _ = self.apply([r], {"action": "fixed", "page": "A#recipe1", "outputCount": 2,
                                     "source": {"page": "Cited", "revision": 5, "quote": "q"}},
                              pages={"A": {"revision": 7}, "Cited": {"revision": 8}})
        self.assertEqual(out["A#recipe1"]["outputCount"], 2)
        self.assertEqual(g.changed_since_verification, [("Cited", 5, 8)])
        g.changed_since_verification.clear()

    def test_unchanged_cited_page_is_not_listed_although_recipe_page_differs(self):
        g.changed_since_verification.clear()
        self.apply([self.recipe("A#recipe1", 1)],
                   {"action": "fixed", "page": "A#recipe1", "outputCount": 2,
                    "source": {"page": "Cited", "revision": 5, "quote": "q"}},
                   pages={"A": {"revision": 7}, "Cited": {"revision": 5}})
        self.assertEqual(g.changed_since_verification, [])


class Pins(unittest.TestCase):
    def test_pinned_hashes_match_the_committed_capture_and_a_mismatch_aborts(self):
        import json
        facts = json.load(open(os.path.join(g.SRC, "verified-facts.json")))
        g.verify_pins(facts)
        facts["capture"]["rawRecipesSha256"] = "0" * 64
        with self.assertRaises(SystemExit):
            g.verify_pins(facts)

    def test_name_ids_pin_is_optional_but_enforced_once_present(self):
        import json
        facts = json.load(open(os.path.join(g.SRC, "verified-facts.json")))
        facts["capture"]["nameIdsSha256"] = "0" * 64
        orig = g.SRC
        with tempfile.TemporaryDirectory() as d:
            for n in ("raw-recipes.json.gz", "page-templates.json.gz"):
                open(os.path.join(d, n), "wb").write(open(os.path.join(orig, n), "rb").read())
            open(os.path.join(d, "name-ids.json.gz"), "wb").write(b"x")
            g.SRC = d
            try:
                with self.assertRaises(SystemExit):
                    g.verify_pins(facts)
            finally:
                g.SRC = orig

    def test_failed_staging_leaves_existing_files_untouched(self):
        with tempfile.TemporaryDirectory() as d:
            a = os.path.join(d, "a"); open(a, "wb").write(b"old")
            with self.assertRaises(Exception):
                g.stage_and_replace([(a, b"new"), (os.path.join(d, "missing-dir", "b"), b"x")])
            self.assertEqual(open(a, "rb").read(), b"old")
            self.assertEqual(os.listdir(d), ["a"])


class Refresh(unittest.TestCase):
    """Offline refresh: injected fetch, patched capture/replace; a failed listing never captures or writes."""

    def run_refresh(self, listing_pages):
        calls = {"capture": 0, "replace": 0}
        it = iter(listing_pages)
        orig = (g.capture_pages, g.stage_and_replace, g.build)
        def cap(titles, fetch=None, pause=None):
            calls["capture"] += 1
            return {t: {"revision": 1, "templates": []} for t in titles}
        def rep(items):
            calls["replace"] += 1
        g.capture_pages, g.stage_and_replace = cap, rep
        g.build = lambda *a, **k: ({}, None)
        try:
            with open(os.path.join(g.SRC, "verified-facts.json"), "rb"):
                pass
            try:
                g.refresh(fetch=lambda params: next(it), pause=lambda s: None)
                err = None
            except SystemExit as e:
                err = e
        finally:
            g.capture_pages, g.stage_and_replace, g.build = orig
        return calls, err

    @staticmethod
    def page(keys, nxt=...):
        j = {"query": {"results": {k: {} for k in keys}}}
        if nxt is not ...:
            j["query-continue-offset"] = nxt
        return j

    def assert_aborted(self, pages):
        calls, err = self.run_refresh(pages)
        self.assertIsNotNone(err)
        self.assertEqual(calls, {"capture": 0, "replace": 0})

    def test_valid_multipage_listing_is_captured_and_replaced_once(self):
        calls, err = self.run_refresh([self.page(["A#r1", "B#r1"], 2), self.page(["C#r1"])])
        self.assertIsNone(err)
        self.assertEqual(calls, {"capture": 1, "replace": 1})

    def test_duplicate_row_across_pages_aborts(self):
        self.assert_aborted([self.page(["A#r1", "B#r1"], 2), self.page(["B#r1", "C#r1"])])

    def test_repeated_or_backwards_continuation_aborts(self):
        self.assert_aborted([self.page(["A#r1"], 0)])
        self.assert_aborted([self.page(["A#r1"], 5), self.page(["B#r1"], 5)])
        self.assert_aborted([self.page(["A#r1"], 5), self.page(["B#r1"], 3)])

    def test_bool_negative_or_non_integer_continuation_aborts(self):
        for bad in (True, -1, "50", 1.5, None):
            self.assert_aborted([self.page(["A#r1"], bad)])

    def test_empty_or_short_continuation_data_aborts(self):
        self.assert_aborted([self.page([])])
        self.assert_aborted([self.page(["A#r1"], 1), self.page([])])
        self.assert_aborted([{"query": {}}])


if __name__ == "__main__":
    unittest.main()
