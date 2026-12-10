#!/usr/bin/env python3
"""Regenerates backend/src/main/resources/mystic-forge/catalog.json from captured GW2 Wiki data.

Offline (default, used by maintainers and CI): reads source/raw-recipes.json.gz (SMW rows for
[[Has recipe source::Mystic forge]]), source/page-templates.json.gz (comment-stripped {{recipe}} templates with sectionRandom per
parent page) and source/verified-facts.json (promotion means) and writes the bundled catalog.
  python3 backend/tools/mystic-forge/generate_catalog.py            # write catalog.json
  python3 backend/tools/mystic-forge/generate_catalog.py --check    # fail if catalog.json is stale

Offline runs (default and --check) first require BOTH captured gzip files to match the hashes pinned in
verified-facts.json ("capture"); a mismatch aborts without writing or blessing anything.

Explicit live refresh (needs network, never used by tests or CI): --refresh re-captures the two source files from the
ArenaNet-hosted GW2 Wiki with finite timeouts, bounded retries and modest pagination. Every requested title must come
back exactly once (MediaWiki "normalized"/"redirects" mappings are applied explicitly); any HTTP/JSON failure, short
or malformed batch aborts BEFORE any file is replaced. Both new captures are fully built and validated in memory and
staged next to their targets first; the two final renames are sequential (each atomic), so this is NOT a multi-file
atomic commit. Refresh never regenerates the catalog and never edits verified-facts.json: it prints the new hashes and
a review step (re-verify the facts/means, update "capture", then run the generator).
Item table: source/item-metadata.json.gz pins name, icon, rarity, type, subtype, weight class, level and infix stat names of every item id the catalogue uses
(GET /v2/items in batches of 200; an id the API does not know falls back to its GW2 Wiki page, fields the wiki does not
give stay null). It is hash-pinned in verified-facts.json ("itemMetadataSha256") and written into catalog.json as "items".
  python3 backend/tools/mystic-forge/generate_catalog.py --refresh-items   # network; re-captures only the item file
Acquisition: source/acquisition-pages.json.gz (optional until captured; hash in verified-facts.json "capture.acquisitionPagesSha256")
holds the rendered Acquisition section of the wiki page of every ingredient item that is no catalogue recipe output, plus the
achievement/prerequisite/collection pages they link to. When it exists, catalog.json items carry "acquisition": ACHIEVEMENT, VENDOR,
CRAFTING or OTHER entries (display only; never quantities or costs) and the generator prints the count per kind and every OTHER item.
  python3 backend/tools/mystic-forge/generate_catalog.py --refresh-acquisition   # network, one request per item page (long)
Source data is untrusted: it is only parsed, never executed or followed.
"""
from decimal import Decimal
import argparse, gzip, hashlib, html, json, os, re, sys, tempfile, time, urllib.error, urllib.parse, urllib.request
from collections import Counter, defaultdict

HERE = os.path.dirname(os.path.abspath(__file__))
SRC = os.path.join(HERE, "source")
OUT = os.path.join(HERE, "..", "..", "src", "main", "resources", "mystic-forge", "catalog.json")
API = "https://wiki.guildwars2.com/api.php"
SMW_QUERY = ("[[Has recipe source::Mystic forge]]|?Has output quantity|?Has output game id|?Has ingredient with id"
             "|?Has mystic forge id|?Has canonical name|limit=50")
PAGE = 50
CLOVER_ID = 19675  # the three Mystic Clover rows are covered by the backend's ForgeReferenceRecipes
UNKNOWN = "UNKNOWN_QUANTITY"
RANDOM_ITEM = "RANDOM_ITEM"
STONE = "philosopher's stone"
LOWER_DUSTS = {"pile of shimmering dust", "pile of radiant dust", "pile of luminous dust", "pile of incandescent dust"}
T6_DUST = "pile of crystalline dust"
SOURCES = {"mystic forge", "mystic"}
ITEMS_API = "https://api.guildwars2.com/v2/items"
ITEM_BATCH = 200
# Items the backend references outside the recipe rows: the Clover reference recipes and the Charm/Symbol category rule.
EXTRA_ITEM_IDS = {19675, 19925, 19976, 19721, 20796, 20799, 89103, 89258, 89216, 89098, 89141, 89182}
RANDOM_WORDS = re.compile(r"random|chance|average|\bor other\b", re.I)


def atomic_write(path, data: bytes):
    d = os.path.dirname(path)
    os.makedirs(d, exist_ok=True)
    fd, tmp = tempfile.mkstemp(dir=d)
    with os.fdopen(fd, "wb") as f:
        f.write(data)
    os.replace(tmp, path)


def sha256(path):
    with open(path, "rb") as f:
        return hashlib.sha256(f.read()).hexdigest()


def fields(template):
    d = {}
    for m in re.finditer(r"^\|\s*([\w ]+?)\s*=\s*(.*)$", template, re.M):
        d.setdefault(m.group(1).lower(), m.group(2).strip())
    return d


ALIASES = {}  # verified Wiki redirect (lowercase) -> canonical page name (lowercase); see load_aliases()


def load_aliases(path):
    """Only the tracked, redirect-verified aliases; no singular/plural, fuzzy or other guessed mapping exists."""
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    aliases = data["verifiedAliases"]
    for k, v in aliases.items():
        if k != k.lower() or v != v.lower() or k == v or v in aliases:
            raise SystemExit("verified-aliases.json: entries must be lowercase, non-identity and not chained: %r" % k)
    return aliases


def canonical(name):
    return ALIASES.get(name, name)


ASK_ID = re.compile(r"\{\{\s*#ask:[^{}]*\[\[\s*Has game id::\s*(\d+)\s*\]\][^{}]*\}\}", re.I)


def parse_ingredient(text):
    """(quantity, lowercase name) or, for the `{{#ask:...[[Has game id::N]]...}}` shape, (quantity, N as int)."""
    m = re.fullmatch(r"(\d+)\s+(.+)", text or "")
    ask = m and ASK_ID.fullmatch(m.group(2).strip())
    if ask:
        return int(m.group(1)), int(ask.group(1))
    # "Name|Display" piped links name the page before the pipe; only a verified redirect alias is mapped to its target.
    return (int(m.group(1)), canonical(m.group(2).split("|")[0].strip().lower())) if m else None


def one_int(v):
    return v[0] if isinstance(v, list) and len(v) == 1 and type(v[0]) is int else None


# Mirrors CategoryRules in the backend: the id-less ingredient names that the Java side knows how to match.
RARITIES = {"basic", "fine", "masterwork", "rare", "exotic", "ascended", "legendary"}
WEAPONS = {"axe", "dagger", "focus", "greatsword", "hammer", "harpoon gun", "longbow", "mace", "pistol", "rifle",
           "scepter", "shield", "shortbow", "spear", "staff", "sword", "torch", "trident", "warhorn"}
RANDOM_GROUPS = {"charm (ingredient)", "symbol (ingredient)"}  # one random recipe per group, see random_groups()


def is_category_name(lower):
    rarity, _, weapon = lower.partition(" ")
    return lower in RANDOM_GROUPS or lower == "relic" or (rarity in RARITIES and weapon in WEAPONS)


def smw_slots(printouts):
    """{index: (qty, id, lowername, name)} or a reason string. Exactly the four unique indices 1..4 are required.
    A slot with a name and no id whose name fits a category rule has id None (a category ingredient)."""
    slots = {}
    for rec in printouts.get("Has ingredient with id", []):
        idx = one_int(rec.get("Has ingredient index", {}).get("item"))
        qty = one_int(rec.get("Has ingredient quantity", {}).get("item"))
        raw_id = rec.get("Has ingredient id", {}).get("item")
        iid = one_int(raw_id)
        names = rec.get("Has ingredient name", {}).get("item", [])
        name = names[0].get("fulltext") if len(names) == 1 and isinstance(names[0], dict) else None
        category = iid is None and raw_id == [] and bool(name) and is_category_name(canonical(name.strip().lower()))
        if idx is None or qty is None or (iid is None and not category) or not name:
            return "ingredient slot missing index/quantity/id/name"
        if idx in slots:
            return "duplicate ingredient slot index %d" % idx
        if qty <= 0 or (iid is not None and iid <= 0):
            return "nonpositive ingredient quantity or id"
        slots[idx] = (qty, iid, canonical(name.strip().lower()), name.strip())
    if sorted(slots) != [1, 2, 3, 4]:
        return "ingredient slot indices are not exactly 1..4"
    return slots


def yield_category(f, seed_name, slots, qty, upper):
    """Verified-mean category of a random Promotion template, or None (no verified mean => unsupported)."""
    ing = [parse_ingredient(f.get("ingredient%d" % i)) for i in range(1, 5)]
    if any(i is None for i in ing):
        return None
    (n1, _), (n2, name2), (n3, name3), (n4, name4) = ing
    if n2 != 1 or name2 != seed_name or name4 != STONE or n3 != 5:
        return None
    if n1 == 250 and name3 == T6_DUST and qty == 10 and upper == 40 and n4 in (5, 10):
        return "commonTierFiveToSix"
    if n1 == 250 and name3 in LOWER_DUSTS and qty == 40 and 190 <= upper <= 200:
        return "commonLowerTiers"
    if n1 == 50 and name3 == T6_DUST and qty == 5 and upper == 12 and n4 == 5:
        return "fineTierFiveToSix"
    if n1 == 50 and name3 in LOWER_DUSTS and qty in (6, 7) and upper == 40:
        return "fineLowerTiers"
    return None


def midpoint(low, high):
    """(low+high)/2 as an exact decimal string: "4", "8.5"."""
    total = low + high
    return str(total // 2) if total % 2 == 0 else "%d.5" % (total // 2)


def matches_slot(ingredient, slot):
    """A named ingredient matches the SMW slot by quantity and name, an #ask ingredient by quantity and item id."""
    qty, ref = ingredient
    return qty == slot[0] and ref == (slot[1] if isinstance(ref, int) and slot[1] is not None else slot[2])


def random_groups(candidates, excluded, exreasons):
    """Three Charm (or Symbol) rows are one random recipe on the wiki: 3 of the category + a Philosopher's Stone make
    one random item of the group. The row with the lowest forge id keeps it (outputs = the group's output items); the
    others are excluded as "same random recipe as forge id N"."""
    groups = defaultdict(list)
    for r in candidates:
        cats = r.get("categoryIngredients", [])
        if len(cats) == 1 and cats[0]["name"].lower() in RANDOM_GROUPS:
            groups[(cats[0]["name"].lower(), json.dumps(r["ingredients"]), cats[0]["count"], r["outputCount"])].append(r)
    dropped = set()
    for rows in groups.values():
        rows.sort(key=lambda r: r["forgeId"])
        outs = list(dict.fromkeys(r["outputItemId"] for r in rows))
        if len(outs) < 2:
            continue
        keep = rows[0]
        keep["outputKind"] = RANDOM_ITEM
        keep["outputs"] = [{"itemId": o} for o in outs]
        keep.pop("yield", None)
        for r in rows[1:]:
            reason = "same random recipe as forge id %d" % keep["forgeId"]
            excluded[reason] += 1
            exreasons.append((r["page"], reason))
            dropped.add(id(r))
    return [r for r in candidates if id(r) not in dropped]


INFUSION_ROW = re.compile(r"\{\{\s*infusion craft table row\s*\|([^{}]*)\}\}", re.I)
INFUSION_CT = re.compile(r"#recipe ct\d+$")
INFUSION_ID_BASE = 1_200_000_000  # above the vendor (1.0e9..1.0e9+200k) and reference (1.1e9+) ids, below the 32-bit limit
INFUSION_ID_STRIDE = 1_000_000    # per table position on the page (0 = creation, 1 = stat change); item ids stay below it
GENERIC_PAGES = {"ascended armor", "ascended weapon", "ring", "charm (ingredient)", "gold fractal weapons"}
GENERIC_REASON = "generic wiki page, no single output"
NO_ITEM_REASON = "plain row page has no single resolved item id"
PLAIN_ROW_PAGES = re.compile(r"Terrier Pup|Eye Infusion$")


def infusion_forge_id(table_index, output_id):
    """Stable synthetic forge id of an infusion table row (these rows have no wiki forge id)."""
    return INFUSION_ID_BASE + table_index * INFUSION_ID_STRIDE + output_id


def name_lookup(name_ids):
    """Lowercase name -> id list; names go through canonical() (verified aliases) before the lookup."""
    return {k.lower(): v for k, v in name_ids.items()}


def table_ingredient(text, table_name, lookup):
    """('item', id, count) / ('same', name, count) for "N Name", or a reason string. A name equal to the table's own name is a
    SAME_NAME category; any other name needs exactly one id."""
    m = re.fullmatch(r"(\d+)\s+(.+?)\s*", text or "")
    if not m or int(m.group(1)) <= 0:
        return "infusion ingredient is not 'N name'"
    count, name = int(m.group(1)), m.group(2)
    if name.lower() == table_name.lower():
        return ("same", name, count)
    ids = lookup.get(canonical(name.lower()), [])
    if len(ids) != 1 or ids[0] <= 0:
        return "infusion ingredient name is unresolved or ambiguous"
    return ("item", ids[0], count)


def infusion_recipes(pages, lookup, excluded, exreasons):
    """One recipe per {{Infusion craft table row}}: output = the row's item id (count 1), ingredients = ingredient1..3 of the
    table + the row's ingredient. A row with an unresolved or ambiguous name stays excluded with a counted reason."""
    recipes = []
    for page in sorted(pages):
        info = pages[page]
        for t_index, table in enumerate(info.get("infusionTables", [])):
            tf = fields(table)
            table_name = tf.get("name", "")
            unknown = bool(RANDOM_WORDS.search(table))
            for r_index, rm in enumerate(INFUSION_ROW.finditer(table), 1):
                rf = {k.strip().lower(): v.strip() for k, _, v in (p.partition("=") for p in rm.group(1).split("|"))}
                key = "%s#infusion table %d row %d" % (page, t_index + 1, r_index)
                texts = [tf.get("ingredient%d" % i) for i in (1, 2, 3)] + [rf.get("ingredient")]
                parsed = [table_ingredient(x, table_name, lookup) for x in texts]
                out = int(rf["item id"]) if re.fullmatch(r"\d+", rf.get("item id", "")) else 0
                reason = next((p for p in parsed if isinstance(p, str)), None)
                if reason is None and (out <= 0 or out >= INFUSION_ID_STRIDE or not table_name):
                    reason = "infusion row has no valid item id or table name"
                if reason is not None:
                    excluded[reason] += 1
                    exreasons.append((key, reason))
                    continue
                agg, cats = {}, {}
                for kind, ref, count in parsed:
                    if kind == "item":
                        agg[ref] = agg.get(ref, 0) + count
                    else:
                        cats.setdefault(ref.lower(), {"name": ref, "count": 0, "wikiPage": ref, "rule": "SAME_NAME"})["count"] += count
                rec = {"forgeId": infusion_forge_id(t_index, out), "page": key, "revision": info["revision"],
                       "outputItemId": out, "outputCount": 1, "ingredients": [[k, v] for k, v in agg.items()]}
                if cats:
                    rec["categoryIngredients"] = list(cats.values())
                if unknown:
                    rec["outputKind"] = UNKNOWN
                recipes.append(rec)
    return recipes


def unique_infusion(recipes, infusion, excluded, exreasons):
    """Adds the infusion recipes; a synthetic id that any other recipe already uses (or repeated) excludes all its copies."""
    count = Counter(r["forgeId"] for r in recipes + infusion)
    for r in infusion:
        if count[r["forgeId"]] > 1:
            excluded["duplicate wiki forge id"] += 1
            exreasons.append((r["page"], "duplicate wiki forge id"))
    return recipes + [r for r in infusion if count[r["forgeId"]] == 1]


def plain_row_output(page, lookup):
    """Page item id of a Mini Terrier Pup / Eye page, or None when its title has no single id."""
    ids = lookup.get(canonical(page.lower()), [])
    return ids[0] if len(ids) == 1 and ids[0] > 0 else None


changed_since_verification = []  # (page, verified revision, current revision) of corrected pages; printed by main()


def load_corrections(path):
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    if data.get("schema") != 1:
        raise SystemExit("verified-corrections.json: unsupported schema")
    return data["corrections"]


def amounts_yield(amounts):
    """{min, max, mean, meanSource, amounts}: mean = sum(count*chance) rounded to 2 decimals when every amount has a
    chance, else the first non-rare count (a single approximate amount is its own mean)."""
    counts = [a["count"] for a in amounts]
    if all("chance" in a for a in amounts):
        mean = sum((Decimal(a["count"]) * Decimal(a["chance"]) for a in amounts), Decimal(0)).quantize(Decimal("0.01"))
    else:
        mean = Decimal(next(a["count"] for a in amounts if not a.get("rare")))
    source = "TYPICAL" if len(amounts) == 1 and amounts[0].get("approximate") else "DISCRETE"
    return {"min": min(counts), "max": max(counts), "mean": str(mean), "meanSource": source,
            "amounts": [dict(a) for a in amounts]}


def apply_corrections(recipes, corrections, excluded, exreasons, pages):
    """Hand-verified corrections keyed by recipe page, applied after the generated rows exist (see verified-corrections.json).
    Returns the corrected recipe list; an unknown page aborts, a page whose revision moved on is listed in changed_since_verification.
    The revision is compared on the wiki page the correction cites (source.page), looked up in pages."""
    by_page = {r["page"]: r for r in recipes}
    excluded_pages = {key for key, _ in exreasons}
    done = Counter()
    for c in corrections:
        named = c["pages"] if c["action"] == "randomMerge" else [c["revisionOf"] if c["action"] == "add" else c["page"]]
        for page in named:
            if page not in by_page and page not in excluded_pages:
                raise SystemExit("verified-corrections.json: page %r is neither in the catalogue nor an excluded row" % page)
        cited = pages.get(c["source"]["page"])
        if cited is not None and cited["revision"] != c["source"]["revision"]:
            changed_since_verification.append((c["source"]["page"], c["source"]["revision"], cited["revision"]))
        done[c["action"]] += 1
        if c["action"] == "fixed":
            r = by_page.get(c["page"])
            if r is None:
                continue
            r.pop("outputKind", None)
            r.pop("yield", None)
            r["outputCount"] = c["outputCount"]
        elif c["action"] == "amounts":
            r = by_page.get(c["page"])
            if r is None:
                continue
            r.pop("outputKind", None)
            r["yield"] = amounts_yield(c["amounts"])
            r["outputCount"] = r["yield"]["min"]
        elif c["action"] == "randomMerge":
            keep = by_page[c["keep"]]
            if keep["outputItemId"] not in c["outputs"]:
                raise SystemExit("verified-corrections.json: %r outputs lack its own output %d" % (c["keep"], keep["outputItemId"]))
            keep["outputKind"] = RANDOM_ITEM
            keep["outputs"] = [{"itemId": i} for i in c["outputs"]]
            keep.pop("yield", None)
            reason = "merged into " + c["keep"]
            for page in named:
                if page != c["keep"] and page in by_page:
                    recipes.remove(by_page.pop(page))
                    excluded[reason] += 1
                    exreasons.append((page, reason))
        elif c["action"] == "statPairs":
            old = by_page.pop(c["page"])
            recipes.remove(old)
            for pair in c["pairs"]:
                new = dict(old, forgeId=pair["forgeId"], page="%s (%s)" % (old["page"], pair["label"]), outputItemId=pair["output"])
                new["ingredients"] = [[pair["input"] if i == c["statIngredient"] else i, n] for i, n in old["ingredients"]]
                new.pop("outputKind", None)
                new.pop("outputs", None)
                new.pop("yield", None)
                recipes.append(new)
        elif c["action"] == "add":
            recipes.append({"forgeId": c["forgeId"], "page": c["page"], "revision": by_page[c["revisionOf"]]["revision"],
                            "outputItemId": c["outputItemId"], "outputCount": c["outputCount"], "ingredients": c["ingredients"]})
        else:
            raise SystemExit("verified-corrections.json: unknown action %r" % c["action"])
    print("corrections applied: " + ", ".join("%s %d" % kv for kv in sorted(done.items())))
    return recipes


def build(raw, pages, facts, rawsha, tplsha, name_ids=None, item_meta=None, corrections=()):
    lookup = name_lookup(name_ids or {})
    means = facts["promotionMeans"]
    excluded = Counter()
    exreasons = []
    candidates = []
    results = raw["query"]["results"]
    for key in sorted(results):
        pr = results[key]["printouts"]
        page = key.split("#")[0]

        def drop(reason):
            excluded[reason] += 1
            exreasons.append((key, reason))

        forge = one_int(pr.get("Has mystic forge id"))
        out = one_int(pr.get("Has output game id"))
        if forge is None and out is None and pages.get(page, {}).get("infusionTables") and INFUSION_CT.search(key):
            continue  # replaced by the {{Infusion craft table row}} build below (one recipe per table row)
        if forge is None and out is None and page.lower() in GENERIC_PAGES:
            drop(GENERIC_REASON)
            continue
        if forge is None and out is None and PLAIN_ROW_PAGES.search(page) and pr.get("Has ingredient with id"):
            out = plain_row_output(page, lookup)
            if out is None:
                drop(NO_ITEM_REASON)
                continue
            forge = infusion_forge_id(2, out)  # plain rows: table position 2, no wiki forge id
        if out == CLOVER_ID:
            drop("covered by the Mystic Clover reference")
            continue
        if forge is None or out is None or not pr.get("Has ingredient with id"):
            drop("source row lacks wiki forge id / output id / ingredient ids (older or custom page)")
            continue
        if forge <= 0 or out <= 0:
            drop("nonpositive forge or output id")
            continue
        qv = pr.get("Has output quantity")
        if not (isinstance(qv, list) and len(qv) == 1 and type(qv[0]) is int and qv[0] > 0):
            drop("output quantity is missing or not a positive integer (display-only/average row)")
            continue
        qty = qv[0]
        slots = smw_slots(pr)
        if isinstance(slots, str):
            drop(slots)
            continue
        info = pages.get(page)
        if info is None:
            drop("no source page templates captured")
            continue
        matches = []
        for entry in info["templates"]:
            tpl = entry["text"]
            f = fields(tpl)
            if f.get("source", "").lower() not in SOURCES:
                continue
            ing = [parse_ingredient(f.get("ingredient%d" % i)) for i in range(1, 5)]
            if any(i is None for i in ing):
                continue
            if not all(matches_slot(ing[i - 1], slots[i]) for i in range(1, 5)):
                continue
            tq = f.get("quantity", "1")
            if not re.fullmatch(r"\d+", tq) or int(tq) != qty:
                continue
            if "output item id" in f and str(out) not in re.split(r"\s*,\s*", f["output item id"]):
                continue
            matches.append((entry, f))
        if len(matches) != 1:
            drop("no unique matching source template" if not matches else "ambiguous source templates")
            continue
        entry, f = matches[0]
        tpl = entry["text"]
        outputs = []
        if "," in f.get("output item id", ""):
            parts = re.split(r"\s*,\s*", f["output item id"].strip())
            if not all(x.isdigit() and int(x) > 0 for x in parts) or len(set(parts)) != len(parts):
                drop("random item output ids are not distinct positive numbers")
                continue
            outputs = [int(x) for x in parts]
        rec = {"forgeId": forge, "page": key, "revision": info["revision"], "outputItemId": out,
               "outputCount": qty, "ingredients": None, "_tpl": tpl}
        agg = {}
        categories = {}
        for i in (1, 2, 3, 4):
            qty_i, id_i, lower_i, name_i = slots[i]
            if id_i is None:
                entry_c = categories.setdefault(lower_i, {"name": name_i, "count": 0, "wikiPage": name_i})
                entry_c["count"] += qty_i
            else:
                agg[id_i] = agg.get(id_i, 0) + qty_i
        rec["ingredients"] = [[k, v] for k, v in agg.items()]
        if categories:
            rec["categoryIngredients"] = list(categories.values())
        if outputs:
            rec["outputKind"] = RANDOM_ITEM
            rec["outputs"] = [{"itemId": i} for i in outputs]
        elif "upper quantity" in f:
            up = f["upper quantity"]
            if not re.fullmatch(r"\d+", up) or int(up) <= qty:
                rec["outputKind"] = UNKNOWN  # outputCount stays the known minimum
            else:
                seed = key.split("#")[0].lower()
                cat = yield_category(f, seed, slots, qty, int(up))
                if cat is not None and cat in means:
                    rec["yield"] = {"category": cat, "mean": means[cat], "meanSource": "WIKI", "min": qty, "max": int(up)}
                else:
                    rec["yield"] = {"mean": midpoint(qty, int(up)), "meanSource": "MIDPOINT", "min": qty, "max": int(up)}
        elif entry["sectionRandom"] or RANDOM_WORDS.search(f.get("name", "")) or RANDOM_WORDS.search(tpl):
            rec["outputKind"] = UNKNOWN
        candidates.append(rec)
    candidates = random_groups(candidates, excluded, exreasons)
    byid = defaultdict(list)
    for r in candidates:
        byid[r["forgeId"]].append(r)
    tplrows = defaultdict(list)
    for r in candidates:
        tplrows[(r["page"].split("#")[0], r["_tpl"])].append(r)
    recipes = []
    for r in candidates:
        if len(byid[r["forgeId"]]) > 1:
            excluded["duplicate wiki forge id"] += 1
            exreasons.append((r["page"], "duplicate wiki forge id"))
        elif len(tplrows[(r["page"].split("#")[0], r["_tpl"])]) > 1:
            excluded["one template matches several rows"] += 1
            exreasons.append((r["page"], "one template matches several rows"))
        else:
            del r["_tpl"]
            recipes.append(r)
    recipes = unique_infusion(recipes, infusion_recipes(pages, lookup, excluded, exreasons), excluded, exreasons)
    recipes = apply_corrections(recipes, corrections, excluded, exreasons, pages)
    recipes.sort(key=lambda r: r["forgeId"])
    ey = sum(1 for r in recipes if "yield" in r)
    unknown = sum(1 for r in recipes if r.get("outputKind") == UNKNOWN)
    random_item = sum(1 for r in recipes if r.get("outputKind") == RANDOM_ITEM)
    cats = Counter(r["yield"]["category"] for r in recipes if r.get("yield", {}).get("meanSource") == "WIKI")
    sources = Counter(r["yield"]["meanSource"] for r in recipes if "yield" in r)
    items = item_table(recipes, facts, item_meta)
    cat = {
        "schemaVersion": 3,
        "source": {
            "name": "Guild Wars 2 Wiki, Semantic MediaWiki [[Has recipe source::Mystic forge]] + {{recipe}} templates",
            "url": "https://wiki.guildwars2.com/",
            "retrievedUtc": pages_meta["retrievedUtc"],
            "rawRecipesSha256": rawsha, "pageTemplatesSha256": tplsha,
            "itemMetadataSha256": item_meta["sha"] if item_meta else None,
            "promotionMeansSource": facts["source"], "promotionMeansRevision": facts["revision"],
            "license": "Text/data contributed to the GW2 Wiki: GNU Free Documentation License 1.3 "
                       "(see mystic-forge/NOTICE.md); Guild Wars 2 game assets remain (c) ArenaNet.",
        },
        "coverage": {
            "sourceRows": len(results), "includedRecipes": len(recipes), "fixedOutput": len(recipes) - ey - unknown - random_item,
            "unknownQuantity": unknown, "randomItem": random_item, "expectedYieldByMeanSource": dict(sorted(sources.items())),
            "expectedYield": ey, "expectedYieldByCategory": dict(sorted(cats.items())),
            "excludedRows": sum(excluded.values()),
            "excludedByReason": dict(sorted(excluded.items())),
            "rowsMissingNewFields": excluded["source row lacks wiki forge id / output id / ingredient ids (older or custom page)"],
            "note": "Lists every wiki Mystic Forge recipe the generator can identify; uncertain ones are marked: a random quantity without a verified mean carries its midpoint (meanSource MIDPOINT), one without numbers is UNKNOWN_QUANTITY, several possible output items are RANDOM_ITEM.",
        },
        "items": items,
        "recipes": recipes,
    }
    return cat, exreasons


def fetch_json(params, tries=3, timeout=30):
    # POST: the wiki's load balancer answers 403 to GET URLs longer than about 2,000 characters (50-title batches).
    body = urllib.parse.urlencode(params).encode()
    last = None
    for attempt in range(tries):
        try:
            req = urllib.request.Request(API, data=body, headers={"User-Agent": "gw2-forge-catalog-tool/1"})
            with urllib.request.urlopen(req, timeout=timeout) as r:
                return json.loads(r.read())
        except Exception as e:  # network/HTTP/JSON failures are retried, then abort the refresh
            last = e
            time.sleep(2 * (attempt + 1))
    raise SystemExit("refresh aborted, nothing written: %s" % last)


def used_item_ids(recipes, facts):
    """Every real item id the catalogue uses: outputs, ingredients and possible outputs of the recipes, the verified vendor
    items and the backend's reference ids. Synthetic forge ids (>= INFUSION_ID_BASE) are not items."""
    ids = set(EXTRA_ITEM_IDS) | {v["itemId"] for v in facts.get("vendors", [])}
    for r in recipes:
        ids.add(r["outputItemId"])
        ids.update(i for i, _ in r["ingredients"])
        ids.update(o["itemId"] for o in r.get("outputs", []))
    return sorted(i for i in ids if 0 < i < INFUSION_ID_BASE)


ITEM_FIELDS = ("name", "icon", "rarity", "type", "subtype", "weightClass", "level", "stats", "source")


def item_table(recipes, facts, item_meta):
    """{id string: {name, icon, rarity, type, subtype, weightClass, level, stats, source}} for every used id; an id without a captured entry aborts."""
    if item_meta is None:
        return {}
    captured = item_meta["items"]
    missing = [i for i in used_item_ids(recipes, facts) if str(i) not in captured]
    if missing:
        raise SystemExit("item-metadata.json.gz lacks %d used item id(s), e.g. %d; run --refresh-items" % (len(missing), missing[0]))
    table = {}
    for i in used_item_ids(recipes, facts):
        e = captured[str(i)]
        if e.get("source") not in ("API", "WIKI") or set(e) != set(ITEM_FIELDS):
            raise SystemExit("item-metadata.json.gz entry %d is malformed" % i)
        table[str(i)] = {k: e[k] for k in ITEM_FIELDS}
    return table


def api_item(entry):
    details = entry.get("details") if isinstance(entry.get("details"), dict) else {}
    sub = details.get("type")
    weight = details.get("weight_class")
    infix = details.get("infix_upgrade") if isinstance(details.get("infix_upgrade"), dict) else {}
    stats = [a["attribute"] for a in infix.get("attributes", []) if isinstance(a, dict) and isinstance(a.get("attribute"), str)
             and a["attribute"] != "AgonyResistance"]
    level = entry.get("level")
    return {"name": entry.get("name") or None, "icon": entry.get("icon") or None, "rarity": entry.get("rarity") or None,
            "type": entry.get("type") or None, "subtype": sub if isinstance(sub, str) and sub else None,
            "weightClass": weight if isinstance(weight, str) and weight else None,
            "level": level if isinstance(level, int) else None, "stats": stats or None, "source": "API"}


def fetch_api_items(ids, tries=3, timeout=30):
    """GET /v2/items?ids=...; the API answers 206 with the known part (200 JSON) and 404 when none of the ids is known."""
    url = ITEMS_API + "?ids=" + ",".join(str(i) for i in ids)
    last = None
    for attempt in range(tries):
        try:
            with urllib.request.urlopen(urllib.request.Request(url, headers={"User-Agent": "gw2-forge-catalog-tool/1"}), timeout=timeout) as r:
                return json.loads(r.read())
        except urllib.error.HTTPError as e:
            if e.code == 404:
                return []
            last = e
        except Exception as e:
            last = e
        time.sleep(2 * (attempt + 1))
    raise SystemExit("item refresh aborted, nothing written: %s" % last)


INFOBOX_FIELD = re.compile(r"^\|\s*(rarity|image)\s*=\s*([^\n|{}]*?)\s*$", re.M | re.I)


def wiki_item(item_id, fetch=fetch_json):
    """Item of an id the API does not know, from the GW2 Wiki: name = SMW "Has canonical name" of the item's subobject, rarity and
    icon from the infobox of its page (icon: the infobox image, else the page's own default file, resolved to a direct URL).
    What the wiki does not give stays null."""
    item = {"name": None, "icon": None, "rarity": None, "type": None, "subtype": None, "weightClass": None,
            "level": None, "stats": None, "source": "WIKI"}
    j = fetch({"action": "ask", "format": "json", "query": "[[Has game id::%d]]|?Has canonical name|limit=2" % item_id})
    results = j.get("query", {}).get("results") if isinstance(j, dict) else None
    if not isinstance(results, dict):
        raise SystemExit("item refresh aborted, nothing written: malformed wiki answer for item %d" % item_id)
    if len(results) != 1:
        return item  # unknown or ambiguous on the wiki: leave every field null
    key, entry = next(iter(results.items()))
    names = entry.get("printouts", {}).get("Has canonical name", [])
    item["name"] = names[0] if names and isinstance(names[0], str) else None
    page = key.split("#")[0]
    j = fetch({"action": "query", "format": "json", "prop": "revisions", "rvprop": "content", "rvslots": "main",
               "redirects": 1, "titles": page})
    pages = j.get("query", {}).get("pages", {}) if isinstance(j, dict) else {}
    text = next((p["revisions"][0]["slots"]["main"]["*"] for p in pages.values() if p.get("revisions")), "")
    head = text.split("\n\n", 1)[0]  # the infobox is the first template of the page
    found = {m.group(1).lower(): m.group(2) for m in INFOBOX_FIELD.finditer(head)}
    item["rarity"] = found.get("rarity", "").strip().capitalize() or None
    image = found.get("image") or page + ".png"
    j = fetch({"action": "query", "format": "json", "prop": "imageinfo", "iiprop": "url", "titles": "File:" + image})
    for p in (j.get("query", {}).get("pages", {}) if isinstance(j, dict) else {}).values():
        info = p.get("imageinfo")
        if info and isinstance(info[0].get("url"), str):
            item["icon"] = info[0]["url"]
    return item


def capture_items(ids, fetch_api=fetch_api_items, fetch_wiki=fetch_json, pause=time.sleep, previous=None):
    """{id string: item} for every id: the API first (batches of 200); an id the API does not return keeps its entry from the
    previous capture when that came from the wiki (level and stats stay null), else it is read from the wiki."""
    previous = previous or {}
    items = {}
    for s in range(0, len(ids), ITEM_BATCH):
        batch = ids[s:s + ITEM_BATCH]
        part = fetch_api(batch)
        if not isinstance(part, list):
            raise SystemExit("item refresh aborted, nothing written: malformed API batch at %d" % s)
        for e in part:
            if isinstance(e, dict) and e.get("id") in batch:
                items[str(e["id"])] = api_item(e)
        print("captured items %d/%d" % (min(s + ITEM_BATCH, len(ids)), len(ids)), flush=True)
        pause(0.2)
    for i in ids:
        old = previous.get(str(i))
        if str(i) in items:
            continue
        if old is not None and old.get("source") == "WIKI":
            items[str(i)] = {"level": None, "stats": None, **old}
            continue
        items[str(i)] = wiki_item(i, fetch_wiki)
        pause(1)
    return dict(sorted(items.items(), key=lambda kv: int(kv[0])))


def refresh_items(facts):
    """Re-captures only source/item-metadata.json.gz for the ids the current sources use; prints the hash to pin."""
    pages, raw, name_ids = load_sources()
    cat, _ = build(raw, pages, facts, "", "", name_ids, None, load_corrections(os.path.join(SRC, "verified-corrections.json")))
    old_path = os.path.join(SRC, "item-metadata.json.gz")
    previous = json.load(gzip.open(old_path))["items"] if os.path.exists(old_path) else {}
    items = capture_items(used_item_ids(cat["recipes"], facts), previous=previous)
    now = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    data = gzip.compress(json.dumps({"retrievedUtc": now, "items": items}, sort_keys=True).encode(), mtime=0)
    atomic_write(os.path.join(SRC, "item-metadata.json.gz"), data)
    wiki = sorted(k for k, v in items.items() if v["source"] == "WIKI")
    print("captured %d items (%d from the wiki: %s)" % (len(items), len(wiki), ", ".join(wiki)))
    print("itemMetadataSha256   %s\nREVIEW STEP: set it in verified-facts.json \"capture\", then run this tool without options." % hashlib.sha256(data).hexdigest())

WIKI = "https://wiki.guildwars2.com"
ACQ_FILE = "acquisition-pages.json.gz"
ACQ_KINDS = ("ACHIEVEMENT", "VENDOR", "CRAFTING", "OTHER")
H2_ACQUISITION = re.compile(r'<h2 id="Acquisition">.*?(?=<div class="mw-heading mw-heading2"|\Z)', re.S)
H3_SPLIT = re.compile(r'<h3 id="([^"]*)"')
ANCHOR = re.compile(r'<a href="(/wiki/[^"]*)" title="([^"]*)">(.*?)</a>', re.S)
IMG_SRC = re.compile(r'<img[^>]*?\bsrc="([^"]*)"')
TAG = re.compile(r"<[^>]+>")


def icon_url(src):
    """Direct file URL of a wiki image from its (thumbnail) path; the wiki serves the original at /images/h/hh/Name.ext."""
    m = re.match(r"/images/(?:thumb/)?(\w/\w\w/[^/]+)", src or "")
    return WIKI + "/images/" + m.group(1) if m else None


def first_icon(fragment):
    m = IMG_SRC.search(fragment)
    return icon_url(m.group(1)) if m else None


def page_link(title):
    return WIKI + "/wiki/" + urllib.parse.quote(title.replace(" ", "_"), safe=":/(),'!*~-._")


def text_of(fragment):
    return html.unescape(TAG.sub("", fragment)).replace("\xa0", " ").strip()


def titled(fragment):
    """[(name, link, icon)] of every wiki anchor in the fragment; the icon is the first image inside the anchor."""
    return [(html.unescape(t), WIKI + h, first_icon(inner)) for h, t, inner in ANCHOR.findall(fragment) if text_of(inner) or "<img" in inner]


def acquisition_entry(kind, name, link, icon=None, **extra):
    e = {"kind": kind, "name": name, "link": link, "icon": icon, "category": None, "requirements": [], "prerequisite": None,
         "cost": [], "disciplines": [], "level": None}
    e.update(extra)
    return e


def acquisition_section(page_html):
    m = H2_ACQUISITION.search(page_html)
    return m.group(0) if m else ""


def named_anchors(fragment):
    """Text anchors (not the image-only ones): [(name, link)] in order, duplicates removed."""
    seen = []
    for h, t, inner in ANCHOR.findall(fragment):
        if text_of(inner) and (html.unescape(t), WIKI + h) not in seen:
            seen.append((html.unescape(t), WIKI + h))
    return seen


def achievement_entries(section, linked, ids_by_name):
    entries = []
    for table in re.findall(r'<table class="[^"]*\bachievementbox\b.*?</table>', section, re.S):
        for block in re.split(r'(?=<tr class="line line-top achievement-row)', table)[1:]:
            head, _, body = block.partition("</tr>")
            ths = re.findall(r"<th.*?</th>", head, re.S)
            names = named_anchors(ths[0]) if ths else []
            if not names:
                continue
            name, link = names[0]
            category = named_anchors(ths[1]) if len(ths) > 1 else []
            cat = {"name": category[0][0], "link": category[0][1], "icon": first_icon(ths[1])} if category else None
            pre = re.search(r"<b>Prerequisite:</b>(.*?)</dd>", body, re.S)
            pre_anchor = named_anchors(pre.group(1)) if pre else []
            prerequisite = ({"name": pre_anchor[0][0], "link": pre_anchor[0][1],
                             "icon": linked.get(pre_anchor[0][0], {}).get("icon")} if pre_anchor else None)
            entries.append(acquisition_entry(
                "ACHIEVEMENT", name, link, first_icon(ths[0]), category=cat, prerequisite=prerequisite,
                requirements=achievement_requirements(name, body, linked, ids_by_name)))
    return entries


def collection_items(body):
    """The collection row of an achievement block (the <dd> after the "Collection" label), not the tier and reward rows that follow."""
    m = re.search(r"<b>Collection</b></dd>\s*<dd>(.*?)</dd>", body, re.S)
    return m.group(1) if m else ""


def achievement_requirements(achievement, body, linked, ids_by_name):
    """A collection that the achievement page describes with one single item ("Collected 21 Items" + one linked page that has an item
    icon) needs that item N times; otherwise each collected item of the achievement row counts once."""
    count = re.search(r"Collected (\d+) Items", body)
    note = [a for a in named_anchors(linked.get(achievement, {}).get("collection", "")) if linked.get(a[0], {}).get("icon")]
    if count and len(note) == 1:
        found = [(note[0][0], note[0][1], linked.get(note[0][0], {}).get("icon"), int(count.group(1)))]
    else:
        found = [(n, l, i, 1) for n, l, i in titled(collection_items(body))]
    return [{"itemId": ids_by_name.get(n), "name": n, "count": c, "link": l, "icon": i} for n, l, i, c in found]


def cost_parts(cell):
    """[{count, name, link, icon}] of a cost cell: the number before each currency icon anchor (1 when there is none)."""
    cost, last = [], 0
    for m in ANCHOR.finditer(cell):
        if "<img" not in m.group(3):
            continue
        number = re.findall(r"\d[\d,]*", text_of(cell[last:m.start()]))
        cost.append({"count": int(number[-1].replace(",", "")) if number else 1, "name": html.unescape(m.group(2)),
                     "link": WIKI + m.group(1), "icon": first_icon(m.group(3))})
        last = m.end()
    return cost


def vendor_name(cell):
    """(name, link) of the vendor cell: its text anchor, else (image-only anchor) the anchor title; None without any anchor."""
    named = named_anchors(cell)
    if named:
        return named[0]
    anchors = titled(cell)
    return (anchors[0][0], anchors[0][1]) if anchors else None


def table_vendor_entries(part):
    """VENDOR entries of the "npc" tables of one section. The columns are found by their header ("Vendor", "Cost..."); a table without
    both is skipped, as are "gray" rows (vendor currently unavailable) and self-exchange rows (the vendor link is also a cost link)."""
    entries = []
    for table in re.findall(r'<table class="[^"]*\bnpc\b.*?</table>', part, re.S):
        rows = re.findall(r"<tr([^>]*)>(.*?)</tr>", table, re.S)
        headers = [text_of(h) for h in re.findall(r"<th[^>]*>(.*?)</th>", rows[0][1], re.S)] if rows else []
        vendor_col = headers.index("Vendor") if "Vendor" in headers else None
        cost_col = next((i for i, h in enumerate(headers) if h.startswith("Cost")), None)
        if vendor_col is None or cost_col is None:
            continue
        for attrs, row in rows[1:]:
            cells = re.findall(r"<td[^>]*>(.*?)</td>", row, re.S)
            if 'class="gray"' in attrs or len(cells) <= max(vendor_col, cost_col):
                continue
            vendor, cost = vendor_name(cells[vendor_col]), cost_parts(cells[cost_col])
            if not vendor or not cost or vendor[1].split("#")[0] in {c["link"] for c in cost}:
                continue
            entry = acquisition_entry("VENDOR", vendor[0], vendor[1], first_icon(cells[vendor_col]), cost=cost)
            if entry not in entries:
                entries.append(entry)
    return entries


def merchant_entries(part):
    """One "Merchant" VENDOR entry for a list item that links the Merchant page and names a price ("Any merchant ... for 15 36")."""
    for item in re.findall(r"<li>(.*?)</li>", part, re.S):
        price = re.search(r'<span class="price".*', item, re.S)
        if 'href="/wiki/Merchant"' in item and price:
            coins = [c for c in cost_parts(price.group(0)) if c["name"].endswith(" coin")]
            if coins:
                return [acquisition_entry("VENDOR", "Merchant", WIKI + "/wiki/Merchant", cost=coins)]
    return []


def vendor_entries(sections):
    merchant, tables = [], []
    for sid, part in sections:
        if sid in (None, "Sold_by"):
            merchant += merchant_entries(part)
            tables += [e for e in table_vendor_entries(part) if e not in tables]
    return merchant[:1] + tables


def crafting_entries(section, title):
    entries = []
    for box in section.split('<div class="recipe-box')[1:]:
        fields = dict(re.findall(r"<dt>(.*?)</dt>\s*<dd>(.*?)</dd>", box, re.S))
        disciplines = [{"name": n, "icon": i} for n, _, i in titled(fields.get("Discipline", "")) if i]
        rating = re.search(r"\d+", text_of(fields.get("Req. rating", "")))
        entry = acquisition_entry("CRAFTING", title, page_link(title), disciplines=disciplines, level=int(rating.group()) if rating else None)
        if (disciplines or entry["level"] is not None) and entry not in entries:
            entries.append(entry)
    return entries


def classify_acquisition(title, page_html, linked, ids_by_name):
    """Acquisition entries of one item from the rendered Acquisition section: achievement tables -> ACHIEVEMENT, vendor tables ("Sold by",
    or directly under the heading) -> VENDOR, recipe boxes -> CRAFTING. A page with none of these (or no Acquisition section) is one
    OTHER entry with the wiki link only, so nothing is silently dropped."""
    section = acquisition_section(page_html)
    parts = H3_SPLIT.split(section)
    sections = [(None, parts[0])] + list(zip(parts[1::2], parts[2::2]))
    entries = (achievement_entries(section, linked, ids_by_name) + vendor_entries(sections) + crafting_entries(section, title))
    return entries or [acquisition_entry("OTHER", title, page_link(title))]


def acquisition_ids(recipes):
    """Every ingredient item id that is not the output (or a possible output) of a catalogue recipe; synthetic forge ids are no items."""
    produced = {r["outputItemId"] for r in recipes} | {o["itemId"] for r in recipes for o in r.get("outputs", [])}
    return sorted({i for r in recipes for i, _ in r["ingredients"]} - produced if recipes else [])


def apply_acquisition(cat, snapshot):
    """Writes items[id].acquisition for every id of acquisition_ids; returns {id string: entries} for the report."""
    ids_by_name = {}
    for k, v in cat["items"].items():
        ids_by_name[v["name"]] = None if v["name"] in ids_by_name else int(k)
    found = {}
    for i in acquisition_ids(cat["recipes"]):
        item = cat["items"].get(str(i))
        if item is None or item["name"] is None:
            continue
        captured = snapshot["items"].get(str(i))
        if captured is None:
            raise SystemExit("%s lacks item %d (%s); run --refresh-acquisition" % (ACQ_FILE, i, item["name"]))
        item["acquisition"] = found[str(i)] = classify_acquisition(item["name"], captured["html"], snapshot["linked"], ids_by_name)
    return found


def load_verified_acquisition(path):
    with open(path, encoding="utf-8") as f:
        data = json.load(f)
    if data.get("schema") != 1:
        raise SystemExit("verified-acquisition.json: unsupported schema")
    return data["entries"]


def apply_verified_acquisition(cat, entries):
    """Hand-curated origin text (verified-acquisition.json): sets note/discontinued on the OTHER entry of each listed item.
    Returns (applied, discontinued, superseded ids); an item without an OTHER entry any more is superseded, an unknown id aborts."""
    applied = discontinued = 0
    superseded = []
    for e in entries:
        item = cat["items"].get(str(e["itemId"]))
        if item is None:
            raise SystemExit("verified-acquisition.json: item %d (%s) is not in the catalogue" % (e["itemId"], e["name"]))
        other = next((a for a in item.get("acquisition", []) if a["kind"] == "OTHER"), None)
        if other is None:
            superseded.append(e["itemId"])
            continue
        other["note"] = e["note"]
        applied += 1
        if e["discontinued"]:
            other["discontinued"] = True
            discontinued += 1
    return applied, discontinued, superseded


def acquisition_report(found, cat):
    counts = Counter(e["kind"] for entries in found.values() for e in entries)
    lines = ["acquisition entries per kind (%d items): %s" % (len(found), ", ".join("%s %d" % (k, counts[k]) for k in ACQ_KINDS))]
    others = sorted((cat["items"][i]["name"], e["link"]) for i, entries in found.items() for e in entries if e["kind"] == "OTHER")
    lines.append("OTHER items (%d):" % len(others))
    lines.extend("  %s  %s" % o for o in others)
    return "\n".join(lines)


def load_acquisition(facts):
    """The pinned acquisition snapshot, or None while it does not exist (then the catalogue carries no acquisition fields)."""
    path, pin = os.path.join(SRC, ACQ_FILE), facts["capture"].get("acquisitionPagesSha256")
    if not os.path.exists(path):
        if pin:
            sys.exit("verified-facts.json pins %s but the file is missing" % ACQ_FILE)
        return None
    if sha256(path) != pin:
        sys.exit("%s hash %s does not match pinned acquisitionPagesSha256 (%s): review the capture and pin it" % (ACQ_FILE, sha256(path), pin))
    return json.load(gzip.open(path))


def parse_page(title, fetch):
    j = fetch({"action": "parse", "format": "json", "page": title, "prop": "text", "redirects": 1,
               "disablelimitreport": 1, "disableeditsection": 1})
    if isinstance(j, dict) and isinstance(j.get("error"), dict) and j["error"].get("code") == "missingtitle":
        return ""  # only a genuinely missing page: the item then becomes OTHER
    text = j.get("parse", {}).get("text", {}).get("*") if isinstance(j, dict) else None
    if not isinstance(text, str):
        raise SystemExit("acquisition capture aborted, nothing written: unexpected wiki answer for %s: %.200s" % (title, j))
    return text


def section_html(page_html, heading_id):
    m = re.search(r'<h(\d) id="%s">.*?(?=<div class="mw-heading|<div id="achievementcontrol"|<script|\Z)' % heading_id, page_html, re.S)
    return m.group(0) if m else ""


def linked_page(page_html):
    """What the classification needs of a page it links to: its icon (item infobox, else the first achievement row) and, for an
    achievement, its "Collection items" section."""
    box = re.search(r'class="infobox-icon".*?<img[^>]*?\bsrc="([^"]*)"', page_html, re.S) or re.search(
        r'achievement-row.*?<img[^>]*?\bsrc="([^"]*)"', page_html, re.S)
    return {"icon": icon_url(box.group(1)) if box else None, "collection": section_html(page_html, "Collection_items")}


def capture_acquisition(ids_titles, fetch=fetch_json, pause=time.sleep):
    """{"items": {id: {"title", "html"}}, "linked": {title: {"icon", "collection"}}}: the Acquisition section of every item page, then the
    achievement and prerequisite pages those sections link to, then the items named by an achievement's collection note."""
    items, linked = {}, {}
    for n, (i, title) in enumerate(ids_titles, 1):
        items[str(i)] = {"title": title, "html": acquisition_section(parse_page(title, fetch))}
        pause(0.2)
        if n % 100 == 0:
            print("captured item pages %d/%d" % (n, len(ids_titles)), flush=True)
    for wanted in (lambda: first_titles(items), lambda: note_titles(linked)):
        for title in sorted(wanted() - set(linked)):
            linked[title] = linked_page(parse_page(title, fetch))
            pause(0.2)
    return {"items": dict(sorted(items.items(), key=lambda kv: int(kv[0]))), "linked": dict(sorted(linked.items()))}


def first_titles(items):
    titles = set()
    for e in items.values():
        for row in classify_acquisition(e["title"], e["html"], {}, {}):
            if row["kind"] == "ACHIEVEMENT":
                titles.add(row["name"])
                titles.update(row["prerequisite"] and [row["prerequisite"]["name"]] or [])
    return titles


def note_titles(linked):
    return {n for v in linked.values() for n, _ in named_anchors(v["collection"])}


def refresh_acquisition(facts):
    """Network capture of source/acquisition-pages.json.gz for every ingredient item without a catalogue recipe; prints the hash to pin."""
    pages, raw, name_ids = load_sources()
    item_meta = {"sha": facts["capture"]["itemMetadataSha256"], "items": json.load(gzip.open(os.path.join(SRC, "item-metadata.json.gz")))["items"]}
    cat, _ = build(raw, pages, facts, "", "", name_ids, item_meta, load_corrections(os.path.join(SRC, "verified-corrections.json")))
    ids_titles = [(i, cat["items"][str(i)]["name"].replace(" ", "_")) for i in acquisition_ids(cat["recipes"])
                  if cat["items"].get(str(i), {}).get("name")]
    snapshot = capture_acquisition(ids_titles)
    snapshot["retrievedUtc"] = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    data = gzip.compress(json.dumps(snapshot, sort_keys=True).encode(), mtime=0)
    atomic_write(os.path.join(SRC, ACQ_FILE), data)
    print("captured %d item pages, %d linked pages" % (len(snapshot["items"]), len(snapshot["linked"])))
    print("acquisitionPagesSha256   %s\nREVIEW STEP: set it in verified-facts.json \"capture\", then run this tool without options." % hashlib.sha256(data).hexdigest())


def load_sources():
    raw = json.load(gzip.open(os.path.join(SRC, "raw-recipes.json.gz")))
    tpl = json.load(gzip.open(os.path.join(SRC, "page-templates.json.gz")))
    pages_meta["retrievedUtc"] = tpl["retrievedUtc"]
    return tpl["pages"], raw, json.load(gzip.open(os.path.join(SRC, "name-ids.json.gz")))["ids"]


HEADING = re.compile(r"^=+[^=\n].*=+[ \t]*$", re.M)


def strip_templates(text):
    """[{"text": template, "sectionRandom": bool}] per {{recipe}} template of the comment-stripped page text.

    sectionRandom: RANDOM_WORDS occur in the prose of the template's section (nearest heading before it to the next
    heading), with every {{recipe}} template removed from that prose and all other text kept."""
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    spans = recipe_spans(text)
    heads = [(m.start(), m.end()) for m in HEADING.finditer(text)]
    result = []
    for start, end in spans:
        lo = max([e for h, e in heads if h < start], default=0)
        hi = min([h for h, _ in heads if h >= end], default=len(text))
        prose, pos = [], lo
        for s, e in spans:
            if lo <= s and e <= hi:
                prose.append(text[pos:s]); pos = e
        prose.append(text[pos:hi])
        result.append({"text": text[start:end], "sectionRandom": bool(RANDOM_WORDS.search("".join(prose)))})
    return result


RECIPE_OPEN = re.compile(r"\{\{\s*recipe\b", re.I)
# the outer table only: its nested "Infusion craft table group" / "... row" templates are inside its balanced span
INFUSION_OPEN = re.compile(r"\{\{\s*infusion craft table(?=\s*[|}])", re.I)


def infusion_tables(text):
    """Every balanced, comment-stripped {{Infusion craft table}} template of the page text."""
    text = re.sub(r"<!--.*?-->", "", text, flags=re.S)
    return [text[a:b] for a, b in recipe_spans(text, INFUSION_OPEN)]


def recipe_spans(text, opener=RECIPE_OPEN):
    out, i = [], 0
    while True:
        m = opener.search(text, i)
        if not m:
            return out
        depth, j = 0, m.start()
        while j < len(text) - 1:
            if text.startswith("{{", j):
                depth += 1; j += 2
            elif text.startswith("}}", j):
                depth -= 1; j += 2
                if depth == 0:
                    break
            else:
                j += 1
        if depth != 0:
            raise SystemExit("refresh aborted: unbalanced template")
        out.append((m.start(), j)); i = j


def map_batch(requested, response):
    """Maps every requested title to exactly one returned page with revision content, or raises ValueError.

    MediaWiki may report "normalized" (from -> to) and, when asked, "redirects" mappings; both are followed explicitly,
    one hop each. A title that is missing, returned twice, returned unrequested, or lacks revision content is a
    short/malformed batch and fails the whole refresh.
    """
    q = response.get("query") if isinstance(response, dict) else None
    if not isinstance(q, dict) or not isinstance(q.get("pages"), (dict, list)):
        raise ValueError("malformed batch: no query.pages")
    returned = q["pages"].values() if isinstance(q["pages"], dict) else q["pages"]
    by_title = {}
    for p in returned:
        if not isinstance(p, dict) or not isinstance(p.get("title"), str):
            raise ValueError("malformed batch: page without a title")
        if p["title"] in by_title:
            raise ValueError("malformed batch: duplicate page %r" % p["title"])
        by_title[p["title"]] = p
    hop = {}
    for key in ("normalized", "redirects"):
        for m in q.get(key, []):
            if not isinstance(m, dict) or not isinstance(m.get("from"), str) or not isinstance(m.get("to"), str):
                raise ValueError("malformed batch: bad %s entry" % key)
            if m["from"] in hop and hop[m["from"]] != m["to"]:
                raise ValueError("malformed batch: conflicting %s mapping for %r" % (key, m["from"]))
            hop[m["from"]] = m["to"]
    mapped, used = {}, set()
    for title in requested:
        resolved = title
        for _ in range(2):  # at most normalization then one redirect
            resolved = hop.get(resolved, resolved)
        page = by_title.get(resolved)
        if page is None or "missing" in page or "invalid" in page:
            raise ValueError("requested title %r was not returned (resolved %r)" % (title, resolved))
        revs = page.get("revisions")
        if not (isinstance(revs, list) and len(revs) == 1 and isinstance(revs[0].get("revid"), int)
                and isinstance(revs[0].get("slots", {}).get("main", {}).get("*"), str)):
            raise ValueError("requested title %r has no revision content" % title)
        if resolved in used:
            raise ValueError("two requested titles resolved to %r" % resolved)
        used.add(resolved)
        mapped[title] = (resolved, page)
    if used != set(by_title):
        raise ValueError("unrequested pages returned: %s" % sorted(set(by_title) - used))
    return mapped


def capture_pages(titles, fetch=fetch_json, pause=time.sleep):
    pages = {}
    for s in range(0, len(titles), PAGE):
        batch = titles[s:s + PAGE]
        j = fetch({"action": "query", "format": "json", "prop": "revisions", "rvprop": "ids|content",
                   "rvslots": "main", "titles": "|".join(batch), "redirects": 1})
        try:
            mapped = map_batch(batch, j)
        except ValueError as e:
            raise SystemExit("refresh aborted, nothing written: %s" % e)
        for title, (resolved, p) in mapped.items():
            rev = p["revisions"][0]
            text = rev["slots"]["main"]["*"]
            pages[title] = {"revision": rev["revid"], "templates": strip_templates(text),
                            "infusionTables": infusion_tables(text)}
            if resolved != title:
                pages[title]["resolvedTitle"] = resolved
        print("captured pages %d/%d" % (len(pages), len(titles)), flush=True)
        pause(1)
    if set(pages) != set(titles):
        raise SystemExit("refresh aborted, nothing written: page coverage is not exact")
    return pages


TABLE_INGREDIENT = re.compile(r"\|\s*ingredient\d*\s*=\s*\d+\s+([^|\n{}\[\]<>]+)")
NAME_PAGES = re.compile(r"Terrier Pup|Eye Infusion$")  # plain rows: Mini Terrier Pups, Jormag/Primordus Left/Right Eye
NAME_BATCH = 15  # SMW rejects disjunctions over 16 conditions ("restrictions on query size")


def names_to_resolve(pages):
    """Ingredient names of every infusion craft table and of the Mini Terrier Pup / Eye recipe templates, plus those
    plain-row page titles themselves (their page item id), sorted."""
    names = set()
    for title, page in pages.items():
        texts = list(page.get("infusionTables", []))
        if NAME_PAGES.search(title):
            names.add(title)
            texts += [t["text"] for t in page["templates"]]
        for text in texts:
            names.update(m.group(1).strip() for m in TABLE_INGREDIENT.finditer(text))
    return sorted(names)


def resolve_names(names, fetch=fetch_json, pause=time.sleep):
    """{page title: sorted ids} through SMW `Has game id` by page title (POST, batched); only non-empty ids are kept
    and every id is kept when SMW returns several. A name not returned or without an id is simply absent."""
    found = {}
    for s in range(0, len(names), NAME_BATCH):
        batch = names[s:s + NAME_BATCH]
        j = fetch({"action": "ask", "format": "json",
                   "query": "||".join("[[%s]]" % n for n in batch) + "|?Has game id|limit=%d" % NAME_BATCH})
        results = j.get("query", {}).get("results") if isinstance(j, dict) else None
        if not isinstance(results, (dict, list)):
            raise SystemExit("refresh aborted, nothing written: malformed name batch at %d" % s)
        for entry in results.values() if isinstance(results, dict) else results:
            ids = sorted({int(v) for v in entry.get("printouts", {}).get("Has game id", [])
                          if isinstance(v, (int, str)) and str(v).isdigit()})
            title = entry.get("fulltext")
            if ids and isinstance(title, str):
                found[title] = ids
        print("resolved names %d/%d" % (min(s + NAME_BATCH, len(names)), len(names)), flush=True)
        pause(1)
    by_lower = {t.lower(): ids for t, ids in found.items()}
    return {n: by_lower[n.lower()] for n in names if n.lower() in by_lower}


def collect_listing(fetch=fetch_json, pause=time.sleep):
    """Page through the SMW listing; any malformed, overlapping or non-advancing page aborts before anything is captured."""
    results, offset = {}, 0
    while True:
        j = fetch({"action": "ask", "format": "json", "query": SMW_QUERY + "|offset=%d" % offset})
        part = j.get("query", {}).get("results") if isinstance(j, dict) else None
        if not isinstance(part, dict) or not part:
            raise SystemExit("refresh aborted: empty/invalid listing page at offset %d" % offset)
        dup = sorted(set(results) & set(part))
        if dup:
            raise SystemExit("refresh aborted: listing pages overlap on %d row(s), e.g. %r" % (len(dup), dup[0]))
        results.update(part)
        if "query-continue-offset" not in j:
            return results
        nxt = j["query-continue-offset"]
        if isinstance(nxt, bool) or not isinstance(nxt, int) or nxt < 0 or nxt <= offset:
            raise SystemExit("refresh aborted: continuation offset %r does not advance from %d" % (nxt, offset))
        offset = nxt
        pause(1)


def refresh(fetch=fetch_json, pause=time.sleep):
    results = collect_listing(fetch, pause)
    titles = sorted({k.split("#")[0] for k in results})
    pages = capture_pages(titles, fetch, pause)
    name_ids = resolve_names(names_to_resolve(pages), fetch, pause)
    now = time.strftime("%Y-%m-%dT%H:%M:%SZ", time.gmtime())
    raw_bytes = gzip.compress(json.dumps({"query": {"results": results}}).encode(), mtime=0)
    tpl_bytes = gzip.compress(json.dumps(
        {"source": "https://wiki.guildwars2.com/", "license": "GW2 Wiki contributors, GFDL 1.3; ArenaNet game data retains its rights",
         "retrievedUtc": now, "pages": pages}).encode(), mtime=0)
    names_bytes = gzip.compress(json.dumps({"retrievedUtc": now, "ids": name_ids}, sort_keys=True).encode(), mtime=0)
    # Build and validate completely (dry run of the real generator) before ANY file is replaced.
    with open(os.path.join(SRC, "verified-facts.json"), encoding="utf-8") as f:
        facts = json.load(f)
    pages_meta["retrievedUtc"] = now
    build(json.loads(gzip.decompress(raw_bytes)), pages, facts, hashlib.sha256(raw_bytes).hexdigest(),
          hashlib.sha256(tpl_bytes).hexdigest())
    stage_and_replace([(os.path.join(SRC, "raw-recipes.json.gz"), raw_bytes),
                       (os.path.join(SRC, "page-templates.json.gz"), tpl_bytes),
                       (os.path.join(SRC, "name-ids.json.gz"), names_bytes)])
    print("refreshed %d rows / %d pages (catalog.json NOT regenerated, verified-facts.json NOT edited)" % (len(results), len(pages)))
    print("rawRecipesSha256     %s" % hashlib.sha256(raw_bytes).hexdigest())
    print("pageTemplatesSha256  %s" % hashlib.sha256(tpl_bytes).hexdigest())
    print("nameIdsSha256        %s (%d names with ids)" % (hashlib.sha256(names_bytes).hexdigest(), len(name_ids)))
    print("REVIEW STEP: re-verify the promotion means / vendor facts and capture counts in verified-facts.json against the\n"
          "new data, update its \"capture\" hashes deliberately, then run this tool without --refresh and commit the diff.")


def stage_and_replace(items):
    """Stage every file beside its target first; only then rename each. Sequential renames: not multi-file atomic."""
    staged = []
    try:
        for path, data in items:
            d = os.path.dirname(path)
            fd, tmp = tempfile.mkstemp(dir=d)
            with os.fdopen(fd, "wb") as f:
                f.write(data)
            staged.append((tmp, path))
        for tmp, path in staged:
            os.replace(tmp, path)
        staged = []
    finally:
        for tmp, _ in staged:
            if os.path.exists(tmp):
                os.unlink(tmp)


def verify_pins(facts):
    """Both captured gzip files must equal the hashes pinned in verified-facts.json; never bless fresh hashes."""
    cap = facts["capture"]
    pins = [("raw-recipes.json.gz", "rawRecipesSha256"), ("page-templates.json.gz", "pageTemplatesSha256")]
    if "nameIdsSha256" in cap:  # optional until the first refresh of the name capture is pinned
        pins.append(("name-ids.json.gz", "nameIdsSha256"))
    if "itemMetadataSha256" not in cap:
        sys.exit("verified-facts.json capture lacks itemMetadataSha256; run --refresh-items and pin the item capture")
    pins.append(("item-metadata.json.gz", "itemMetadataSha256"))
    for name, key in pins:
        actual = sha256(os.path.join(SRC, name))
        if actual != cap.get(key):
            sys.exit("%s hash %s does not match pinned %s (%s): stale/changed capture; review it and update "
                     "verified-facts.json deliberately" % (name, actual, key, cap.get(key)))


def compact_json(cat):
    """Header objects pretty-printed; one line per item and per recipe (keeps thousands of entries from becoming ~100k lines)."""
    head = {k: v for k, v in cat.items() if k not in ("recipes", "items")}
    body = json.dumps(head, indent=1, separators=(",", ": "))
    items = ",\n".join("  %s:%s" % (json.dumps(k), json.dumps(v, separators=(",", ":"))) for k, v in cat["items"].items())
    lines = ",\n".join(" " + json.dumps(r, separators=(",", ":")) for r in cat["recipes"])
    return (body[:-2] + ',\n "items": {\n' + items + '\n },\n "recipes": [\n' + lines + "\n ]\n}\n").encode()


def print_excluded(exreasons):
    """Excluded rows grouped by reason with their page names (stdout only)."""
    grouped = defaultdict(list)
    for key, reason in exreasons:
        grouped[reason].append(key)
    for reason, keys in sorted(grouped.items()):
        print("\nEXCLUDED %d: %s" % (len(keys), reason))
        for key in sorted(keys):
            print("  " + key)


pages_meta = {}


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--check", action="store_true")
    ap.add_argument("--refresh-items", action="store_true", help="live re-capture of source/item-metadata.json.gz only (network)")
    ap.add_argument("--refresh-acquisition", action="store_true", help="live capture of source/acquisition-pages.json.gz (network; long)")
    ap.add_argument("--refresh", action="store_true", help="live re-capture of the source files (network); never regenerates")
    a = ap.parse_args()
    ALIASES.clear()
    ALIASES.update(load_aliases(os.path.join(SRC, "verified-aliases.json")))
    if a.refresh:
        refresh()
        return
    with open(os.path.join(SRC, "verified-facts.json"), encoding="utf-8") as f:
        facts = json.load(f)
    if a.refresh_items:
        refresh_items(facts)
        return
    if a.refresh_acquisition:
        refresh_acquisition(facts)
        return
    verify_pins(facts)
    pages, raw, name_ids = load_sources()
    item_meta = {"sha": facts["capture"]["itemMetadataSha256"],
                 "items": json.load(gzip.open(os.path.join(SRC, "item-metadata.json.gz")))["items"]}
    cat, exreasons = build(raw, pages, facts, facts["capture"]["rawRecipesSha256"],
                           facts["capture"]["pageTemplatesSha256"], name_ids, item_meta,
                           load_corrections(os.path.join(SRC, "verified-corrections.json")))
    for page, verified, current in changed_since_verification:
        print("corrected page changed since verification: %s (verified revision %s, now %s)" % (page, verified, current))
    snapshot = load_acquisition(facts)
    found = apply_acquisition(cat, snapshot) if snapshot else {}
    verified = apply_verified_acquisition(cat, load_verified_acquisition(os.path.join(SRC, "verified-acquisition.json")))
    print("verified acquisition: applied %d, discontinued %d, superseded %d %s" % (verified[0], verified[1], len(verified[2]), verified[2]))
    data = compact_json(cat)
    json.loads(data)  # the compact form must stay valid JSON
    if a.check:
        with open(OUT, "rb") as f:
            current = f.read()
        if current != data:
            sys.exit("catalog.json is stale; rerun without --check")
        print("catalog.json is current")
        if snapshot:
            print(acquisition_report(found, cat))
    else:
        atomic_write(OUT, data)
        print(json.dumps(cat["coverage"], indent=1))
        print_excluded(exreasons)
        if snapshot:
            print(acquisition_report(found, cat))


if __name__ == "__main__":
    main()
