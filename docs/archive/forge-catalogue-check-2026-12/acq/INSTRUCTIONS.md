# Acquisition sweep: Forge ingredients without a known origin

Each item in your chunk (`acq/chunk-NN.json`, a list of `[itemId, name]`) is a Mystic Forge ingredient. It cannot be bought on the Trading Post (account bound or soulbound), and our catalogue has no origin for it beyond a wiki link. The page shows "?" for it.

Find out from the **Guild Wars 2 wiki** how a player gets it.

- **Wiki access:** POST only to `https://wiki.guildwars2.com/api.php` with User-Agent `gw2-catalogue-check`, at most one request every 4 seconds (`sleep 4`). Use `action=parse&page=<name>&prop=text&format=json&formatversion=2` and read the Acquisition section. Vendor tables appear in the rendered HTML. No personal data in requests.
- **Trading Post first:** some items may be Trading Post tradeable after all (the selection included NoSell items). If the wiki shows a Trading Post box, set `kind` OTHER with summary "Trading Post" and do not research further.
- **For each item, record:**
  - `kind`: VENDOR | ACHIEVEMENT | REWARD_TRACK | CRAFTED_ELSEWHERE | DROP | CONTAINER | OTHER | DISCONTINUED
  - `summary`: one short English line a player understands, e.g. "Sold by Miyani for 1 Spirit Shard", "Reward from World vs. World reward tracks", "Daily from a Place of Power (25 Quartz Crystal)".
  - `vendor`: if a vendor sells it, the first vendor's name and its cost as `[{count, currency}]`. Coin cost goes in copper.
  - `discontinued`: the wiki quote if the item can no longer be obtained, else null.
  - `wikiPage`: the page you read.
- **Write** `acq/result-NN.json` (a list of objects `{itemId, name, kind, summary, vendor, discontinued, wikiPage}`) and `acq/result-NN.md` (a table, plus your request count).
- **Final reply:** 2 lines with the counts per kind.

Edit nothing else. Do not touch Docker or servers.
