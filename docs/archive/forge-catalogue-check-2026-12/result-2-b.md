# Forge hand check pilot 2, agent b

| page | verdict | one-line reason |
|---|---|---|
| Sabetha's Assaulter Crucible (Infused)#recipe1 | ok | Recipe and revision match; Ecto has only a festival vendor (catalogue placeholder) |
| Recipe: Satchel of Vigorous Student Armor (Master)#recipe1 | ok | Matches; Mystic Coin vendors missing from catalogue |
| Ethereal Sea-Life Infusion#infusion table 1 row 4 | ok | Row 4 = 25 Elaborate Totem -> 106337 (Healing), matches API |
| Berserker's Aetherized Vermilion Staff#recipe1 | ok | Matches; vendor gaps for Zealot's staff and Hydrocatalytic Reagent |
| Mistforged Glorious Hero's Pauldrons#recipe1 | ok | Matches; ascended 89089 League vendor missing from catalogue |
| Chest of Legendary Shards#recipe6 | ok | Shard of Arah recipe matches; Thermocatalytic Reagent vendor missing |
| Recipe: Box of Carrion Barbaric Armor (Rare)#recipe1 | ok | Matches; Mystic Coin vendors missing |
| Jormag Right Eye Infusion#infusion table 1 row 1 | ok | Row 1 = 150 Leaf Fossil -> 94948 (Concentration), matches API |
| Gift of the Homesteader#recipe1 | ok | Matches; Mystic Clover vendors missing |
| Recipe: Satchel of Hearty Masquerade Armor (Rare) (level 35)#recipe1 | ok | Catalogue right; local wikiUrl drops "(level 35)" and opens a different recipe page |

## Acquisition gaps (catalogue placeholder, wiki names a vendor)
- Mystic Coin 19976: Manfred Njallson, Wizard's Vault, SAB Weekly Trader
- Glob of Ectoplasm 19721: Candy Corn Vendor (Halloween only)
- Zealot's Aetherized Indigo Staff 99128: 30 gold + 500 Magnetite Shard (Vorri, Raid Encounters Magnetite Exchange Operative, Zazzl)
- Hydrocatalytic Reagent 95813: master craftsmen / Research Merchant, 50 Research Note per 10
- Thermocatalytic Reagent 46747: master craftsmen, 14s 96c per 10
- Mistforged Glorious Hero's Pauldrons (ascended) 89089: League Armor Vendors (marks, ecto, shards of glory)
- Mystic Clover 19675: Miyani, Mystic Forge Attendant/Keeper, Lyhr, BUY-4373, Dugan, League Vendor, Manfred Njallson

## Other observations
- Local site bug: wikiUrl is built from the item name, not the page title, so pages with a disambiguation suffix such as "(level 35)" link to the wrong page.
- The catalogue models "Black Lion Commemorative Sprocket" (a choice container) as a VENDOR for Gift of Ascension and Static Assault Knight Power Core. Not checked on the wiki.
- Jormag Right Eye Infusion's main recipe (Pristine Dragon's Right Eye + 250 Ecto + 50 Corrupted Lodestone + 1 Amalgamated Draconic Lodestone) is not in the catalogue; the wiki gives no output id for it.
- None of the 10 is marked historical or discontinued.

## Request counts
- Wiki API: 22 POST requests (10 recipe pages, 11 ingredient pages rendered for vendor tables, 1 check of the wrong wikiUrl target); at least 3.2 s apart
- GW2 API: 1 request (39 ids)

## What made it hard
- "Sold by" vendor tables are SMW queries, so the wikitext is empty; I had to fetch rendered HTML (large, up to 830 KB) and read the icon alt text to get the currency.
- Two ingredients (Carrion Gladiator Chestplate, Hearty Masquerade Raiments) have no wiki page under the API name; I used the API flags (TP tradeable) instead.
- "Vigorous Student Coat" redirects to the generic "Student Coat" page.
