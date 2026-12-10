# Forge catalogue check: batch 4 (whole-dropdown units)

Follow `pilot/INSTRUCTIONS-3.md` completely: data checks D1-D6, page checks P1-P8, two verdicts, wiki limit, read-only rules. Read it first. These changes and additions apply:

1. **Your input** is `pilot/b4/chunk-NN.json`. It is a list of **units**. A unit is one item tile with **all** the recipes in its recipe-path dropdown (`recipes[]`, each with the same context fields as in batch 3).
   - Check every recipe of the unit with the data checks.
   - Judge the dropdown **once per unit** (P1).
   - One wiki page usually covers the whole unit, so fetch it once.
2. **Decided rules.** Do not report these as issues again:
   - **Layout variant C:** only Mystic Forge steps make a recipe FULL. Material-storage items always count as basic, even when they have a Forge promotion. An ingredient made by ordinary crafting (a discipline recipe) counts as basic, and the page will say "Craft with <discipline>". In P5, judge against this rule. Your context's `detailLayout` is still the old variant B, so report only the cases where variant C would still look wrong. Cycles do not count.
   - FULL pages will always show the material list.
   - Recipe-path labels will be fixed. In P1, **propose the label** for each recipe, in the form "<stat or deciding difference> · <deciding ingredient>", e.g. "Precision · 25 Vicious Claw".
   - Origins of ingredients without a source will be swept separately. Under D4, just list them in `acquisitionGaps` with the wiki source. Do not repeat them as page issues.
   - The wiki link will be built from the page title, and EXPECTED rows have empty ingredient ids. Skip P3 for the "(level N)" type and skip P7.
   - Amalgamated Gemstone, the Mad King runes/sigils and the toy tonics are already known.
3. **Discrete amounts** ("x or y (rare chance)"): give corrected entries as `{"outputKind":"DISCRETE","amounts":[x,y],"note":"<wiki quote>"}`.
4. **Output:**
   - `pilot/b4/result-NN.json`: a list with one object per **recipe**, using the batch-3 fields plus `"unit"` and `"proposedLabel"`.
   - `pilot/b4/result-NN.md`: the short table plus the request counts.
   - Your final reply: 3 lines with the counts and the most important finding.
