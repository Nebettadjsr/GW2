# Player and page purpose

Product Owner input of 2026-11-30. This document says who the application is for and what a player
wants on each page. It guides planning, story acceptance and every page design; the reusable UI rules
derived from it are in [FRONTEND_UX_GUIDELINES](FRONTEND_UX_GUIDELINES.md) section 14.

## Who the application is for

Beginners and casual players with small to medium accounts who enjoy crafting, and for whom 10, 20 or
50 gold is still a lot of money: perhaps up to 10,000 achievement points, not every mount or expansion,
at most one to three legendary items, or a legendary that still looks unaffordable.

Not the audience: players who already earn 10 to 50 gold per hour in events and maps.

Every visible text is read by someone who knows Guild Wars 2 but not programming.

## The problems we solve, most serious first

1. **I need gold now.** A Gem Store item is on sale; gems cost gold, so I need 50, 100 or 200 gold
   quickly. Without high magic find and luck no map pays that much in half an hour, but crafting can.
   The quickest version: Crafting Profit with "Use own materials" off and "Allow buying" on: buy for
   about 10 gold, craft for a few minutes, sell for about 50 gold after Trading Post fees, repeat.
   How much the market can absorb (order book depth) limits this, which is why that project exists.
2. **My storage is full.** Wood no longer fits, 3,000 Bloodstone Dust keeps piling up: is it junk to
   delete, or can it become some gold?
3. **I am building my first legendary.** It takes weeks or months of saving; I want to see what is
   still missing and what the rest costs, and find that recipe again quickly every time.
4. **Do not spend what I am saving.** If my legendary needs 250 Globs of Ectoplasm, Crafting Profit
   must not suggest recipes that use them up (reservations in Bank, Materials and character inventory).
5. **Magic find.** I salvage ectos to raise magic find with luck; selling the dust only lowers the cost.

## What the player wants on each page

| Page | The player's question |
| --- | --- |
| Home | Search engines must find it (SEO). Someone with no idea must grasp the benefit in moments: the problems above in that order, then the tricks that make the app worth it (the beginner tips section). No setup manual, no API-key talk beyond the unavoidable. |
| Crafting Profit | Which crafts bring gold now, from what I own or with buying allowed? Where is the material I would use (which character, Bank)? |
| Crafting Discovery | Which recipes I do not know yet are worth learning (an investment, not quick gold)? |
| Mystic Forge | What do I still need for this recipe, what does the rest cost, and where do I get each part (vendor, currency, waypoint)? Progress bars serve the long build; favourites are planned. |
| Ecto Salvage | Does salvaging ectos for luck pay off, and how much does the dust give back? |
| Bank, Materials | What do I have, and what must Crafting Profit leave alone? These pages are also the account knowledge Profit and Forge build on. |
| Characters | A nice-to-have overview, not part of crafting or profit. Its crafting link: open an inventory item in Mystic Forge or Crafting Profit to see what it can become. Keep it light. |

## Feature ideas from this analysis (not yet planned)

- Account-wide item search: where is this item in my account?
- Crafting Profit shows where a material lies, so the player does not search the account.
- Mystic Forge favourites: "my recipes" with their progress at the top of the page.
