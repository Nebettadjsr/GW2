/**
 * The "Details for nerds" texts, one list per page: a keyword and its short bullets.
 * Owner-reviewed wording (STORY-WEB-453); do not reword without the owner.
 */
export interface NerdsEntry {
  readonly keyword: string
  readonly bullets: readonly string[]
}

export type NerdsPage = 'profit' | 'discovery' | 'forge' | 'ecto'

export const nerdsTexts: Record<NerdsPage, readonly NerdsEntry[]> = {
  profit: [
    {
      keyword: 'Recipes',
      bullets: [
        'Only recipes your account knows: unlocked, learned by any character, or learned automatically.',
        "All: every known recipe; a discipline: only its recipes; a character entry: only that character's discipline.",
        'Sub-components can only use recipes from the same selection.',
      ],
    },
    {
      keyword: 'Characters',
      bullets: [
        "Each step needs a character with the discipline at the recipe's level.",
        'With All or a discipline, steps can be split across characters.',
        'A character entry plans with that one character only.',
      ],
    },
    {
      keyword: 'Same item, several recipes',
      bullets: [
        "When two recipes both work, the one of the parent's discipline wins.",
        'Otherwise the cheaper one wins.',
      ],
    },
    {
      keyword: 'Your materials',
      bullets: [
        'Only with "Use own materials" on.',
        "Counted from Materials, Bank and every character's bags and equipped gear.",
        'Shared inventory slots are not counted.',
        'Soulbound items only for steps their own character does.',
        'Bound copies are used before tradeable ones.',
        'Each unit is used once per plan, never twice.',
      ],
    },
    {
      keyword: 'Set-aside items',
      bullets: [
        'With "Exclude set-aside items" on, the set-aside amount is never used.',
        "Bank, Materials and each character's bags count separately.",
        'Equipped gear cannot be set aside.',
        'Buying replacements is still allowed with "Allow buying" on.',
      ],
    },
    {
      keyword: 'Value of your materials',
      bullets: [
        'Owned materials are never free.',
        'With a TP price: what selling would bring (Sell price mode, minus 15% fee).',
        'Without: crafting cost at your buy prices, else vendor value.',
        'No value at all: counted as 0 and marked ⚠.',
      ],
    },
    {
      keyword: 'Craft or buy',
      bullets: [
        'Leftovers made earlier in the same plan are used first, then owned copies.',
        'For the rest: craft or buy, whichever costs less.',
        'Cost includes the value of the own materials a craft would use.',
      ],
    },
    {
      keyword: 'Plan order',
      bullets: [
        'Only with "Use own materials" and "Allow buying" both on.',
        'First every craft possible without buying, then crafts with buying.',
        'So the craft count never falls below what your stock allows.',
      ],
    },
    {
      keyword: 'Expert mode',
      bullets: [
        'Only works with "Use own materials" and "Allow buying" both on.',
        'Also tries the cheapest way per craft: may sell own materials and buy a part instead.',
        'More crafts wins; same count: higher profit wins.',
        'Then the row has an ⓘ and the detail lists what to sell.',
        'That sale value is already in the profit, not added twice.',
      ],
    },
    {
      keyword: 'Buying',
      bullets: [
        'Only with "Allow buying" on.',
        'Instant buy = lowest sell listing; Listing buy = highest buy order.',
        'Only Trading Post purchases; merchant prices are not used.',
        'No price never means free: that route is blocked.',
      ],
    },
    {
      keyword: 'Max buy',
      bullets: [
        'Gold limit for all purchases of one recipe together; 0 = no limit.',
        'Over the limit: that craft is retried once, spending the least gold.',
        'Still over: crafting stops there.',
      ],
    },
    {
      keyword: 'Sell value',
      bullets: [
        'Instant sell = highest buy order; Listing sell = lowest sell listing.',
        'Price × items made; shown before the fee.',
      ],
    },
    {
      keyword: 'Order book',
      bullets: [
        'Instant buys and sells walk every price level, not just the best one.',
        'Only for rows with a profit; listing prices stay one price.',
        'Not used when both Listing buy and Listing sell are chosen.',
        'Owned materials are never priced this way.',
      ],
    },
    {
      keyword: 'Average sell price',
      bullets: [
        'First line of the detail: average price per item over all counted crafts.',
        'Instant sell walks the order book, so it can be below the best price.',
        'The ⓘ opens About TP prices.',
      ],
    },
    {
      keyword: 'Craft count at real prices',
      bullets: [
        'Crafts stop where the next one would lower the total profit.',
        'Or where the TP runs out, or Max buy is reached.',
        'Then the count shows "x of y" and the reason.',
      ],
    },
    {
      keyword: 'Order book age',
      bullets: [
        'Shared by all players, reused for 10 minutes.',
        '"checking prices": book still loading, best prices used meanwhile.',
        '"best offer only": no book available, best prices used.',
      ],
    },
    {
      keyword: 'Craft count',
      bullets: [
        'Simulated craft by craft, using up materials as it goes.',
        'At most 250 crafts per recipe.',
        'A recipe making several items: crafts rounded up, extras kept for later.',
        'Leftover parts help later crafts; leftovers at the end earn nothing.',
      ],
    },
    {
      keyword: 'Time-gated items',
      bullets: [
        '"Craft time-gated items" off: never crafted; owned or bought copies still count.',
        'On: crafted as often as needed.',
        'The app does not know if you already crafted one today.',
      ],
    },
    {
      keyword: 'Research Notes',
      bullets: [
        'Taken from your wallet, then leftovers, then by crafting Peer Reviewed Research.',
        'Crafted Notes cost their real materials.',
        'Wallet Notes are valued at the cheaper Peer Reviewed Research recipe; marked ≈.',
      ],
    },
    {
      keyword: 'Other currencies',
      bullets: [
        'Counted with exact amounts from your wallet.',
        'No gold value: profit is marked *.',
        'Unknown wallet is not zero: the craft count stays unconfirmed.',
        'No craft possible: figures show one example craft.',
      ],
    },
    {
      keyword: 'Columns',
      bullets: [
        'Materials, Sell value and Profit cover all counted crafts.',
        'Materials = own materials value + bought materials + Research Note value.',
        'Profit = Sell value − 15% fee − Materials.',
        'ROI = Profit ÷ Materials; "—" when Materials is 0 or unknown.',
      ],
    },
    {
      keyword: 'Not tradeable output',
      bullets: [
        'Account bound or soulbound on acquire.',
        'Sell value and ROI show "?".',
        'Profit is grey with *, without a minus sign.',
      ],
    },
    {
      keyword: 'Display filters',
      bullets: [
        'Hide craftable 0, recipes not allowed, profit ≤ 0 (per craft or total).',
        'They only hide rows; numbers do not change.',
        'Not tradeable rows are never hidden by the profit filter.',
      ],
    },
    {
      keyword: 'Detail',
      bullets: [
        'Recalculated when opened, so it can differ if data changed.',
        'Shopping list shows the price per item the plan used.',
      ],
    },
    {
      keyword: 'Limits',
      bullets: [
        'At most 2,500 of one material per plan.',
        'At most 50,000 calculation steps per recipe; then marked "Incomplete".',
        'Amounts too large to calculate block the recipe instead of guessing.',
      ],
    },
    {
      keyword: 'Data age',
      bullets: [
        'Account data: your last synchronized snapshot, not the live game.',
        'Prices: the last price snapshot; they can change before you buy.',
        'Results are reused for up to 60 seconds, only while no input changed.',
      ],
    },
  ],
  discovery: [
    {
      keyword: 'Candidates',
      bullets: [
        'Only recipes you can learn by discovery in the crafting window.',
        'Any recipe with a recipe flag (recipe sheets, learned automatically …) is left out.',
        "Only the selected discipline, up to the character's current level.",
      ],
    },
    {
      keyword: 'Already known',
      bullets: [
        'Unlocked for the account (e.g. recipe sheets): not shown.',
        'Known by the selected character: not shown.',
        'Known only by another character: still shown.',
      ],
    },
    {
      keyword: 'Sub-components',
      bullets: [
        "Only recipes of the selected discipline up to the character's level.",
        "Uses recipes unlocked for the account, the character's own and auto-learned ones.",
        'Recipes known only by another character are not used (unlike Crafting Profit).',
        'Other discoverable recipes may be used too.',
      ],
    },
    {
      keyword: 'Market profit',
      bullets: [
        'The table ignores what you own.',
        'One attempt per recipe; a recipe making several items counts them all.',
        'Profit = Sell value − 15% fee − Materials.',
      ],
    },
    {
      keyword: 'Prices',
      bullets: [
        'One setting for both sides.',
        'Worst case – instant: buy at the lowest sell listing, sell to the highest buy order.',
        'Best case – listing: buy with a buy order, sell with a listing.',
        'Best prices only; the order book is not used here.',
      ],
    },
    {
      keyword: 'Materials',
      bullets: [
        'Every ingredient at its price in the chosen mode.',
        'An ingredient with a price is never crafted here.',
        'No price in that mode: valued at its crafting cost, same rules, all the way down.',
        'Something without any price below it: Materials and Profit "—".',
      ],
    },
    {
      keyword: 'Sell value',
      bullets: [
        'Output price × items made, before the fee.',
        'No TP price: Sell value and Profit "—".',
        'Account bound or soulbound on acquire: Sell value, Profit and ROI "?".',
      ],
    },
    {
      keyword: 'ROI',
      bullets: [
        'Profit ÷ Materials, whole percent.',
        '"—" when Materials is 0 or Profit is unknown.',
        'Rows with "—" always sort last.',
      ],
    },
    {
      keyword: 'Currencies',
      bullets: [
        'Wallet currencies are not counted as owned in the table.',
        'A recipe needing a currency shows "—", unless the currency can be crafted on the way.',
      ],
    },
    {
      keyword: 'Time-gated items',
      bullets: [
        'Always allowed: crafted as often as needed.',
        'The app does not know if you already crafted one today.',
      ],
    },
    {
      keyword: 'Only with owned materials',
      bullets: [
        'Keeps recipes the character can make from owned materials without buying.',
        'Crafting parts from owned materials counts.',
        'Only hides rows; numbers do not change.',
      ],
    },
    {
      keyword: 'Owned materials',
      bullets: [
        "Bank, Materials and every character's bags and equipped gear.",
        'Shared inventory slots are not counted.',
        'Soulbound items only of the selected character.',
        'Set-aside items are not excluded on this page.',
      ],
    },
    {
      keyword: 'Detail',
      bullets: [
        'Personal view: your materials first, buying allowed, no gold limit.',
        'Same price mode as the table.',
        'Own materials count at what selling would bring (minus 15% fee).',
        'Also compares selling own materials and buying a part instead; the more profitable plan wins.',
        'Shows owned and missing amounts, what to buy and its cost.',
      ],
    },
    {
      keyword: 'Profit is information',
      bullets: [
        'A loss does not remove a recipe.',
        'Discovering still unlocks it and gives crafting experience.',
      ],
    },
    {
      keyword: 'Limits',
      bullets: [
        'At most 2,500 of one material per attempt.',
        'At most 50,000 calculation steps per recipe; then marked "Incomplete".',
      ],
    },
    {
      keyword: 'Data age',
      bullets: [
        'Account data: your last synchronized snapshot, not the live game.',
        'Prices: the last price snapshot; they can change before you buy.',
      ],
    },
  ],
  forge: [
    {
      keyword: 'Recipe list',
      bullets: [
        'Taken from the GW2 Wiki, bundled with the app; checked recipes only.',
        'A recipe whose output or amounts are unclear is left out.',
        'Random results are only kept for verified Material Promotions.',
        'Mystic Clover recipes are shown for their inputs only, with no output promised.',
      ],
    },
    {
      keyword: 'One project',
      bullets: [
        'Plans exactly the recipe and amount you choose.',
        'No profit search and no gold limit.',
        'The plan follows one fixed path, not the cheapest one.',
      ],
    },
    {
      keyword: 'Amount',
      bullets: [
        'Equipment and fixed results: the total number of items you want.',
        'Rounded up to whole Forge attempts; extra items are kept for later steps.',
        'Materials: the output you want, default 250.',
      ],
    },
    {
      keyword: 'Material Promotions',
      bullets: [
        'Result per attempt is random: minimum, maximum and an expected average.',
        'Reused seed = the smaller of seed and guaranteed minimum.',
        'Attempts = (output wanted − reused seed) ÷ (expected average − reused seed), rounded up.',
        'One seed is bought or taken once; later attempts reuse seeds from earlier results.',
        'Only the guaranteed minimum counts as items you will have.',
      ],
    },
    {
      keyword: 'Path choice',
      bullets: [
        'Each part: owned copies first (if used), then leftovers, then its producer.',
        'Producer order: crafting recipe, then Mystic Forge recipe, then merchant.',
        'Same producer type: the lowest recipe id wins.',
        'A fixed recipe replaces a random one.',
        'A part with no producer is bought on the Trading Post.',
      ],
    },
    {
      keyword: 'Crafting steps',
      bullets: [
        "Need a character with the discipline at the recipe's level.",
        'A recipe you have not learned is still listed, but marked locked.',
        'Forge steps need no character.',
      ],
    },
    {
      keyword: 'Material price',
      bullets: [
        'Instant buy: lowest sell listing.',
        'Buy order: highest buy order.',
        'No price is never free: the cost is marked partial.',
      ],
    },
    {
      keyword: 'Use own materials',
      bullets: [
        'No (default): nothing you own is used.',
        'Yes: every owned unit counts, set-aside items included.',
        "Bank, Materials, every character's bags and equipped gear.",
        'Shared inventory slots are not counted.',
        'Soulbound items in bags only for their own character; Bank items for any Forge step.',
        'A Forge step uses Bank stock plus the bags of one character only.',
        'That is the character holding most of its ingredients; bags are never combined.',
      ],
    },
    {
      keyword: 'Value own materials',
      bullets: [
        'Changes only the value, never which items are used.',
        'Yes: tradeable items at instant sell price minus 15% fee.',
        'Not tradeable: crafting cost, else vendor value; otherwise listed as unpriced.',
        'No: own materials count as 0.',
      ],
    },
    {
      keyword: 'Reduce amount by owned items',
      bullets: [
        'Only for fixed results, not for random ones.',
        'No: craft the full amount.',
        'Yes, Tradable only, Untradable only: subtract owned copies of that kind.',
        'Owned copies used this way cost nothing.',
      ],
    },
    {
      keyword: 'Daily cooldowns',
      bullets: [
        'Craft: time-gated parts are crafted; not every batch is possible today.',
        'Buy: owned copies first, the rest bought, never crafted.',
        'Not offered for Materials.',
      ],
    },
    {
      keyword: 'Mystic Forge promotions',
      bullets: [
        'Do not allow: parts are bought instead of promoted.',
        'Allow: a promotion is used only when it is profitable and costs less than buying the part.',
        'Only the guaranteed minimum counts; promotions are never chained.',
        'A fixed recipe for the same item always wins.',
        'Not offered for Materials.',
      ],
    },
    {
      keyword: 'Merchant items',
      bullets: [
        "Philosopher's Stone, Mystic Crystal, Eldritch Scroll: Spirit Shards.",
        'Bottle of Elonian Wine and Mystic Runestone: fixed gold price.',
        'Obsidian Shard: Karma; Bloodstone Shard: Spirit Shards.',
        'Bought in whole batches; extras kept for later steps.',
      ],
    },
    {
      keyword: 'Mystic Clover',
      bullets: [
        'Owned Clovers first.',
        'Missing ones: about 31% chance per attempt, attempts rounded up.',
        "Each attempt: Obsidian Shard, Mystic Coin, Glob of Ectoplasm, 6 Philosopher's Stones.",
        'An estimate, never guaranteed: no guaranteed output is shown.',
      ],
    },
    {
      keyword: 'Research Notes',
      bullets: [
        'Wallet first; the rest by crafting Peer Reviewed Research (150 Notes each).',
        'Owned Peer Reviewed Research is opened first.',
        'Wallet Notes are valued at the cheaper Peer Reviewed Research recipe.',
        'Unknown wallet: no shortfall is claimed.',
      ],
    },
    {
      keyword: 'Other currencies',
      bullets: [
        'Spirit Shards, Karma and others: exact amounts, never turned into gold.',
        'They make the margin conditional.',
      ],
    },
    {
      keyword: 'Remaining gold cost',
      bullets: [
        'Trading Post purchases at your price mode plus merchant gold.',
        'Owned materials are not part of it.',
        'Unpriced items: the cost is marked partial.',
      ],
    },
    {
      keyword: 'Proceeds',
      bullets: [
        'Sold at the instant sell price; best price only, no order book.',
        'Fixed results: price × items crafted.',
        'Random results: price × expected items after seed reuse, rounded down.',
        '15% TP fee taken off once.',
      ],
    },
    {
      keyword: 'Margin or profit',
      bullets: [
        'Net proceeds − remaining gold cost − wallet Notes value − own materials value.',
        'Called profit only with Value own materials Yes and nothing unpriced.',
        'Otherwise conditional; with any unknown price it shows "—".',
      ],
    },
    {
      keyword: 'Savings compared to buying',
      bullets: [
        'Buying the whole amount at your price mode − the same costs as above.',
        'Fixed results only.',
      ],
    },
    {
      keyword: 'Material readiness',
      bullets: [
        'Only for fixed results with Use own materials Yes.',
        'Each recipe level splits equally among its ingredients.',
        'Owned parts, their components and affordable merchant buys count as ready.',
      ],
    },
    {
      keyword: 'Limits',
      bullets: [
        'At most 24 levels deep and 20,000 steps; then the plan is marked incomplete.',
        'Amounts too large to calculate stop the plan instead of guessing.',
      ],
    },
    {
      keyword: 'Data age',
      bullets: [
        'Account data: your last synchronized snapshot, not the live game.',
        'Prices: the last price snapshot; they can change before you buy.',
      ],
    },
  ],
  ecto: [
    {
      keyword: 'Calculated in your browser',
      bullets: [
        'All numbers are worked out on this page from the prices and your Luck.',
        'Changing a setting updates the result at once, without a new request.',
      ],
    },
    {
      keyword: 'Ecto amount',
      bullets: [
        'Whole Ectos only; a fraction is dropped.',
        'An empty or negative amount counts as 0.',
      ],
    },
    {
      keyword: 'Salvage yields',
      bullets: [
        'Dust and Luck per Ecto come from the GW2 Wiki salvage research.',
        'They are averages, not guaranteed drops.',
        "Expected Dust and Luck = amount × the selected kit's average; fractions are kept.",
      ],
    },
    {
      keyword: 'Kit choice',
      bullets: [
        'The kit row sets the yields; the tool button sets the cost per use.',
        'Changing the kit row picks its default tool.',
      ],
    },
    {
      keyword: 'Salvage tool cost',
      bullets: [
        'Coin cost per use × amount, rounded to whole copper.',
        'Mystic kit: coin part only; the Mystic Forge Stones are not counted.',
        'Black Lion kit: 12 Gems per use, shown apart and never turned into gold.',
      ],
    },
    {
      keyword: 'Ecto value',
      bullets: [
        'Ectos you own are ignored; every Ecto is priced at market.',
        'Instant buy: walks the sell listings from the cheapest up.',
        'Buy order: the highest buy order × amount.',
      ],
    },
    {
      keyword: 'Dust value',
      bullets: [
        'Instant sell: walks the buy orders from the highest down.',
        'Listing sell: the lowest sell listing × expected Dust.',
        '15% TP fee is taken off, then rounded down to whole copper.',
        'This rounding may differ by a copper from other pages.',
      ],
    },
    {
      keyword: 'Order book',
      bullets: [
        'Shared by all players and reused for 10 minutes.',
        'Missing book: the best single price is used for the whole amount.',
        'Book too short: the rest uses the best single price.',
        'About TP prices says when either case happened.',
      ],
    },
    {
      keyword: 'Effective cost',
      bullets: [
        'Ecto value + tool coin cost − Dust value after fee.',
        'A negative result means the Dust is worth more than you spend.',
        'Missing Ecto or Dust price: no result instead of 0.',
      ],
    },
    {
      keyword: 'Cost per 1,000 Luck',
      bullets: [
        'Effective cost ÷ expected Luck × 1,000, rounded to whole copper.',
        'Gems are not included.',
      ],
    },
    {
      keyword: 'Your Luck',
      bullets: [
        'Consumed Luck is read from your account; not loaded is unknown, not zero.',
        'Magic Find from Luck follows the GW2 Wiki Luck table, 0% to 300%.',
        'Your percent is the highest step your Luck has reached.',
        'Other Magic Find sources (gear, guild, achievements) are not counted.',
      ],
    },
    {
      keyword: 'Magic Find targets',
      bullets: [
        'Next +1%, +5%, +10% and the 300% cap; targets stop at 300%.',
        'Luck needed = target step − your consumed Luck.',
        'Ectos needed = Luck needed ÷ Luck per Ecto, rounded up.',
      ],
    },
    {
      keyword: 'Target costs',
      bullets: [
        'Same kit, tool, prices, order book and fee rules as the main result.',
        "Priced for that target's own Ecto amount.",
        'Value consumed = Ectos only; After Dust sale = effective cost.',
      ],
    },
    {
      keyword: 'Data age',
      bullets: [
        'Prices: the last stored price snapshot.',
        'Refresh rereads the stored Ecto and Dust prices, then the order books; no live fetch.',
        'Luck: your last synchronized account data.',
      ],
    },
  ],
}
