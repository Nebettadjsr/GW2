# UI Specification

Page-specific browser behavior and the layouts the Product Owner has accepted. Reusable presentation
rules (accessibility, color system, typography, feedback, responsive composition) are in
[FRONTEND_UX_GUIDELINES](FRONTEND_UX_GUIDELINES.md); calculation behavior is in
[DOMAIN_SPEC](DOMAIN_SPEC.md); responsibilities and API contracts are in
[ARCHITECTURE](ARCHITECTURE.md). Dated entries record accepted Product Owner decisions: preserve those
layouts during maintenance and take a deliberate redesign to the Product Owner first.

## 1. Material protection

Bank keeps the original slot order and empty cells, grouped into 30-slot tabs with ten square
tiles per row and an occupied/available count. Materials keeps backend category/position order.
Do not merge duplicate Bank stacks or collapse empty cells to make the grid denser.

**Wording: "Set aside" (owner decision, 2026-12-02; replaces "Keep" of 2026-12-01).** One idea, one
word everywhere. Visible texts: menu entry **Set aside…**; editor title "Set aside <item>"; the tile shows no
note (the quantity is only in its aria-label); detail note "250 set aside in Bank" (per source); Crafting Profit toggle **Exclude
set-aside items**; its (i) panel "3 items set aside" and "Change in Bank · Materials · Characters";
empty-selection warning "Set aside an item in Bank or Materials first."; backend-not-confirmed notice
"Set-aside items could not be excluded for this result."; accessible labels in the same words (for
example "Set aside Ecto", "setting aside N"). No visible "keep", "kept", "protect", "reserve" or
"exclusion" for this feature.

**Bank and Materials header (owner decisions, 2026-12-02 and 2026-12-03).** There is no separate
header box any more. The page title row (section 11) carries **Refresh** and, in the info place,
**About setting aside**; Bank and Materials have no Back button. The item grid starts directly under the
title row. To the left of the grid, at its top, stand the selection line "Set aside: 8 items." (no
"Changes are saved automatically"; changes still save at once) and below it the **Select all** /
**Deselect all** button. To the right of the grid stays the set-aside list (below). The grid itself
keeps its place in the middle and its natural width. **About setting aside** (the info-button style of
section 11, the dialog pattern of "About TP prices") opens this owner-approved text:
- Heading "About setting aside".
- "Saving up for a legendary? Set aside the materials you need."
- Two lines, stacked, the leading words bold: "**Click** a stack: set aside all of it." and
  "**Right-click → Set aside…**: only part, e.g. 250 of 300 Ectos."
- "In Crafting Profit, tick **Exclude set-aside items** and every recipe is calculated without them."
- Close button.
The old "Click an item to keep it for later…" sentence is removed. Activation remains a separate
Crafting Profit choice.

**Selection bar (STORY-WEB-484).** The bar is rendered only once the page's data is present (`bank.data` / `materials.data` not null), so it appears at its final place, directly left of the centred grid, in the same render as the grid and never slides. While loading there is no bar. The loading placeholder of the tool pages ("Checking your GW2 API key…") carries the same header slots as the real header (a disabled idle Refresh status and the info place), so the real header replaces it at the same height.

**Set-aside list beside the grid (owner decision, 2026-12-03).** Right of the grid, per section (Bank
tab, Materials category) that has set-aside items: one heading "<section name> · Set aside", then one
line per item with two aligned columns: the item name (left, names start at the same place) and the
quantity (right-aligned): the number for a partial amount ("250"), **all** for a whole item or stack.
"Set aside" appears only in the heading, never in each line. Same small note text style for both kinds
of line. Sections without set-aside items show nothing.

Bank and Materials tiles are fully clickable. A click on the checkbox, background, icon or
quantity toggles keeping exactly once, as does keyboard activation. Every accepted change
is saved immediately; there is no global Save/Discard control or pending-change text. The
Product Owner accepted the final stack and note presentation after publication on 2026-11-17.

On Materials, clicking NONE or a finite reservation selects ALL; clicking ALL clears it.
On Bank, clicking an actual stack changes only that stack: fully kept becomes 0; partial or
0 becomes the stack's full current count. Preserve the other stacks and save the new total
as the item's fixed target. A manual total outside the supported range leaves the existing
reservation and native checkbox state unchanged. Numeric entry and stale layouts allocate
in ascending current Bank slot order. The kept target remains fixed after rearranging,
splitting, absence or low stock. Materials item-wide actions and legacy/bulk ALL retain
their meaning; they do not become permanent reservations of particular old slot numbers.

Right-click, ContextMenu or Shift+F10 opens **Set aside…**, **Open Crafting Profit** and **Open Mystic Forge**. The Forge entry opens the Mystic Forge page filtered by that item. The character inventory opens the same menu with the same entries, including **Set aside…** for that character (DOMAIN_SPEC §9.1, decision of 2026-11-30: similar screens behave alike). Character inventory tiles follow the Bank tile rules of this section: each eligible tile has the same protection checkbox (Bank eligibility rule, DOMAIN_SPEC §9.1) to exclude it from Crafting Profit, click toggles the stack, solid yellow border for finite reservations, mixed checkbox state, accessible "setting aside N" labels and a note list beside the inventory grid; there are no bulk or preset actions there. The two navigation entries are offered only where they can find something: **Open Mystic Forge** for items in at least one Mystic Forge recipe, **Open Crafting Profit** for items in at least one ordinary crafting recipe (public sets loaded once per session on the first menu open; while unloaded or after a failed load both are shown, and **Set aside…** is unaffected). A character-inventory item in no recipe still opens the menu with **Set aside…** only.

**Arriving from a right-click (owner decision, 2026-12-01).** **Open Crafting Profit** and **Open Mystic Forge** put the page's calculation settings and display filters back to their defaults (Crafting Profit: the default settings and filters a new player gets; Mystic Forge: Category All, no Type or Rarity filter, default calculation settings) and set the item in the search. Only this entry resets; opening the page from the navigation keeps the saved choices. Set-aside items (this section) are never reset.

The quantity editor is a small centered modal with one numeric input and Apply/Cancel;
accept whole numbers from 0 to 2,147,483,647, zero clears, and invalid input stays visible
with an explanation. The Profit shortcut fills the existing search with the cached item
name (item ID if unavailable), allowing the existing ingredient search to find uses for it.
Opening the menu or cancelling the editor changes no reservation. Keep the menu within
the viewport, preserve keyboard operation and restore focus to its trigger on dismissal.

Finite reservations use a **solid yellow border**, distinct from ordinary tiles and the
ALL selection outline. Both fully covered and partially covered stacks use that border;
partial stacks also have the native mixed checkbox state, while untouched duplicates
stay ordinary. Provide accessible "setting aside N" labels but draw no clipped "Keep N" text
inside the tile. A compact readable note list sits to the right of each Bank tab grid and
each Materials category grid, reflowing below it when needed within supported tool widths. Deduplicate
notes per grid and show cached item name (honest Item #ID fallback), saved fixed target and
source without clamping the target to stock. Keep horizontal scrolling within the grid;
the page must not overflow. Tile titles and ARIA labels use cached item names with an ID
fallback. Distinguish protection from its Crafting Profit activation state without
interfering with item links, quantity display or keyboard navigation.

Selections are independent per page, including when the same item type occurs in both stores. One top-level button toggles Select all / Deselect all; Bulk, category and preset actions act atomically on their eligible items (a mixed group becomes ALL; only a fully ALL group clears) with a single preference write. Bulk actions affect displayed selectable item types and preserve stored selections for absent items. Materials also has a Select all / Deselect all toggle per category: a partial category becomes fully selected first; a full category is deselected. Tier and special presets appear only on Materials and use the same toggle behavior. Place T1–T6 below the Intermediate Crafting Materials heading, left of its category toggle on the same line above the tiles; place the four-item preset equivalently in Advanced Crafting Materials. Other categories and the other page remain unchanged. Every Materials tile has a checkbox; Bank uses the ingredient eligibility rule in DOMAIN_SPEC §9.1. These controls and the independent store selection were confirmed by the Product Owner on 2026-11-08.

Provide preset buttons for every intermediate-material tier (T1 through T6), including families such as dust and blood. Basic crafting materials and gemstones are excluded from these presets; users can still select them individually. Provide an additional preset selecting Mystic Clovers, Mystic Coins, Globs of Ectoplasm and Obsidian Shards; its visible button label is "Clovers, coins, ecto & obsidian", with a tooltip naming the four full item names. Presets apply immediately and are saved automatically like any other selection change. The design must allow further presets. Verify exact item-ID membership from game data; do not infer crafting tier from rarity or select unrelated items automatically. These membership choices were confirmed by the Product Owner on 2026-11-07.

Crafting Profit has a protection toggle and selected-item count. The checkbox is labelled exactly "Exclude set-aside items" and sits in the calculation panel's right-hand checkbox column, in this order: Use own materials; Allow buying; Exclude set-aside items; Craft time-gated items; Expert mode. The Calculation heading occupies the full width alone; the first checkbox aligns with the Discipline selection below it. Crafting Profit has no Mystic Forge checkbox, roots or nested routes (Mystic Forge is its own destination between Discovery and Ecto Salvage). Below "Craft time-gated items" sits the last checkbox "Expert mode" followed by an (i) button and nothing else (Discovery has none). It is off by default and enabled only while "Use own materials" and "Allow buying" are both on; otherwise it is greyed and shown unticked, while the stored choice is kept. The profit request sends `expertMode` only when it is ticked and both prerequisites are on. The (i) opens a popup built like "About TP prices" (muted comparison rows, a bridge line, a green "sell logs" row, a red "buy planks" row and a bold green result): intro "Sometimes your materials are worth more on the Trading Post than the part you would craft from them.", the example "you need 10 Elder Wood Planks" (30 logs sell for 10s 20c after the 15% fee; 10 planks cost 8s 0c; selling the logs and buying the planks gives +10s 20c, −8s 0c, = +2s 20c) and the closing "The detail lists which materials to sell. The calculation takes a few seconds longer." Protection is unchecked by default for a new account/browser; saved per-account activation is kept, not reset per visit. A tiny (i) control at the end of the protection row hides the committed unique item count and the Bank and/or Materials selection links in a hover/focus panel: it stays open while the pointer moves from the icon into the panel and while focus is inside, closes on Escape, and has an accessible name. Links reflect which stores have committed selections (Bank, Materials, and Characters when a character stack is reserved). The empty-selection warning floats separately without shifting the layout. Attempting to activate it without a committed selection must show a short popup/floating warning explaining that nothing is selected; do not imply that stock is being protected. Repeated Materials tiles and item-wide ALL selections must remain coherent; Bank finite allocations may intentionally differ across stacks of the same item.

Crafting Profit calculates on **Calculate** (bottom right of the Calculation box, Enter in Max buy works too). Changing the scope, a value or a check only changes the form. The button is enabled only while the form differs from the last calculation and no calculation is running; otherwise it is disabled. Opening the page, Refresh, Try again, automatic recovery, the return after set-aside edits elsewhere and arrival from another page still calculate on their own, using the form as shown.


Remember the saved selection and activation setting per verified account on the same browser.
Account changes must not display or apply another account's preferences. If browser storage
cannot save preferences, retain coherent in-memory state and disclose that persistence is
unavailable. Returning to Crafting Profit applies changed reservations once to the active
calculation; edits on Bank/Materials do not start crafting calculations in hidden screens.
An unchanged return keeps the matching completed selected detail; an unfinished or mismatched
request must not install a stale explanation. Calculation behavior belongs in
`DOMAIN_SPEC.md`, section 9.1.

## 2. Characters

The Product Owner approved the roster and Equipment/Inventory layouts through direct pairing on 2026-11-08. Preserve these choices when updating tests or adding Builds. Each character occupies one full-width row with six top-aligned, left-aligned columns: name and level/race/profession; crafting disciplines; playtime; deaths; creation date; next birthday. Use local profession/discipline icons and the profession's color for the level/race/profession line; inactive crafting disciplines are muted. Show playtime per day, deaths per hour, relative creation age plus its date, and time to next birthday plus its date. Unknown values stay unknown. The overview uses cached roster facts without fetching every character's detail/build/equipment to decorate the rows.

Place a Sort by dropdown at the right end of the Roster title row (not in the page header). Default to playtime descending (most used first); alternatives are nearest birthday first, oldest first, deaths descending, alphabetic name, and alphabetic profession. Missing sort values follow known values; ties use character name. Sorting is local presentation and does not fetch or recalculate data. Keep horizontal overflow within the roster region on constrained desktop widths.

Equipment is the primary detail view. Make slots, item names and rarity easy to scan, so ascended/legendary equipment and remaining lower-quality or empty slots can be identified. Use labels as well as rarity colors. Provide Inventory and Builds sections. Inventory presents a bag layout with empty slots (confirmed 2026-11-07): bags in order, empty cells visible, and uninstalled bag positions marked as such; the backend contract is `GET /api/account/characters/{name}/inventory`. Character detail header: the selected character's name is the page title (the roster keeps "Characters"), with "← All characters" as the right-aligned action of the Character title row instead of the header; a small local profession glyph before the name, the subtitle `Lvl {level} {race} {active elite or base profession}`, and no routine "may be out of date"/"last synchronized" prose (real loading, failure, retry, grant, missing-data and incompatibility notices stay). Directly under the title, above the Equipment/Inventory tabs, one shared compact summary shows playtime, deaths, creation date and time to the backend-supplied next birthday (unknown stays "unknown", never zero) and the crafting disciplines one per line with tiny local icons, rating and inactive marker. The selected Equipment/Inventory tab has a filled `--color-raised` surface. Layout (desktop): no facts column; one continuous ten-cell-per-row square grid of all installed bags' slots (supplied bag/slot order, no per-bag headings or forced line breaks), compact vertical bag-icon rail right (all positions kept, uninstalled marked, no invented capacity/lock state, no click/filter/sort/drag). The page is wide enough for the three regions; the grid scrolls within its own region rather than the document. Show a refresh-required state (not an empty bag) when the saved layout is unavailable. Discovered Recipes is omitted; Map Completion remains deferred (Product Owner decision 2026-11-07).

Preserve roster position/selection when returning from details, and provide clear back/character navigation. Item links, readable quantities, keyboard access, loading/freshness/error states and account-switch cleanup must be considered in the concrete design.

Builds pairing direction (2026-11-08, #166): Skills precedes Traits. Land and aquatic skills are two compact rows of five square icons, with an environment marker at the left; names and descriptions belong in hover/focus tooltips. Three wide specialization strips stack vertically, using their actual artwork and large specialization emblem on the left. Each strip progresses horizontally through three tiers: an automatic minor trait at mid-height, then its three major alternatives stacked vertically. Selected major traits and automatic minors remain bright; unselected majors are dimmed. Place ordinary traits only by backend tier/order, retaining unplaced references separately. Trait tooltips show the supplied description and effect facts with icons. Center Skills and Traits together as one block, retaining their shared left edge. Reuse the right-hand saved-template selector; omit a second build/profession/active heading and routine saved-time prose. The Product Owner liked this composition and requested the shared centering; the Product Owner accepted the final centered layout on 2026-11-08.

In character details, the shared summary has five equal-height columns in this order: crafting disciplines, playtime, deaths, creation date, next birthday. Align all columns at the top and their contents left. The Inventory grid itself is horizontally centered; its compact bag rail is attached on the right without shifting that center line. Inventory and Equipment use the same 60px square tiles.

Equipment follows the approved Hero-panel composition: armor down the left, two weapon sets beneath it, local profession artwork in the middle, attributes above the accessories on the right. The accessory group has back item, both accessories and relic across its first row; amulet and both rings occupy the three right-hand columns below. Aquatic equipment is below that group. Fishing, Jade Bot and harvesting tools form one bottom row aligned with the lower edge of the last weapon slot; fishing and Jade Bot are horizontally centered together, and the artwork ends above them. Do not add armor dye swatches. Scale positions and artwork with the shared tile size rather than leaving the former oversized equipment canvas.

Render actual rarity borders, item names, stats and effect details in hover/focus tooltips, including runes, sigils, infusions, gathering glyphs and relic effects when supplied. Normal item tooltips contain player information, not API limitations, refresh instructions or implementation notes. Unknown effects must not be fabricated. The values block uses the in-game attribute icons, row order and derived-value pairing; a small gear opens game-mode and Reinforced Armor options. Do not restore an Equipment stats heading, weapon-set buttons, Update equipment button or technical explanatory prose. The underlying calculation scope and limitations belong in DOMAIN_SPEC §56.

Equipment template selectors are compact adjacent numbered buttons aligned right on the same line as the Equipment/Inventory navigation, with a distinct selected state and an unobtrusive marker for the actual in-game active tab. Do not add another full-width tab strip or prose explaining that an inspected tab is not in use. Builds retains the approved adjacent saved-build tabs. Preserve in-game order and initially select the active tab in each section. Browsing never changes the game. Build and equipment selections are independent. Provide keyboard operation and a visible focus state; derive any unavailable slots from reliable data without inventing an unlock or purchase workflow.

Build specializations use full in-game-style trait rows (Product Owner decision, issue #164): every minor and major choice of the specialization is visible in tier order and the selected traits are highlighted. The compact selected-only view is rejected. Specialization background artwork is shown when the backend supplies it and is optional otherwise. The backend supplies these rows via `GET /api/account/characters/{name}/build-tabs` (`minorTraits`/`majorTraits` per specialization; unresolved choices stay explicit and are not invented). Each trait carries its documented `specializationId`, `tier`, `order` (0 is valid for both) and `slot` plus a `placement` of `ORDINARY`, `NONSTANDARD`, `CONFLICT` or `UNRESOLVED`; place a row by tier/order only when `ORDINARY`, never by array position.

The screenshots do not authorize public sharing, exports, a 3D character renderer or additional statistics. The Builds page layout described in section 2 was explicitly accepted by the Product Owner on 2026-11-08; the full trait rows and saved-build tabs need no repeated decision. Domain scope is in `DOMAIN_SPEC.md`, section 56.

Builds sizing refinement (2026-11-08): use the Equipment composition's content width for the centered Skills/Traits block, scaling the trait artwork, emblems, tiles and spacing proportionally. Skills retain their tile size, with slightly enlarged, cropped pictures and a narrow inner black edge inside the light border.

## 3. Account & settings: account controls and owner administration

Present the saved own-account counts as a compact summary grid inside the Account data card,
with clear labels and prominent numbers. Reflow to fewer columns when needed within supported
tool widths; keep refresh date/source metadata separate from the count summary. The Product
Owner accepted the owner-only Accounts/catalog/actions layout on 2026-11-11 and the revised
regular-user layout on 2026-11-12. Preserve both accepted layouts during maintenance.

Ordinary layout (STORY-WEB-474, owner decision 2026-12-11): the page is called "Account & settings" for everyone. For a connected ordinary player the key box and the Account data card stand side by side (`.page--split`), each half the width and the same height; the key box keeps its inner order and its buttons sit at the bottom of the box. Below 900 px the two boxes stack. No sentence about shared items, recipes and prices and no shared service line stand below the boxes. "Data refreshed" lists the refresh scope with a space after each comma. A count is never shown as 0 unless that source was published empty; "Not loaded yet", "Unknown" and "may be out of date" are distinct, and sources the key does not permit are omitted. Owner layout (2026-12-12, `.page--owner-row`): the key box, Account data and Accounts stand in one row; the first two share the free width, Accounts is as wide as its content, all three are equally high, and below 1100 px they stack. The other owner boxes are unchanged. No layout shift (STORY-WEB-484): while a stored key connects or restores, or the owner check is `checking`, the page already carries the predicted class: `.page--owner-row` when the layout hint `gw2.ownerLayout` (`localStorage`, every access in try/catch; written when the owner layout appears, removed when the check settles as `not-owner`) is set, otherwise `.page--split`. With the hint, everything below the page header is `visibility: hidden` until the check settles; without it (ordinary players, an owner's first visit) nothing waits. The hint affects only layout and never shows owner content.

Profit colours: the title row's info place carries a radiogroup "Profit colors" with two radio buttons, "Red | Green" and "Red | Blue", each word in its own fixed colour (`#ff9990` / `#88d4a1` / `#5fb0ff`). "Red | Blue" sets `--color-success` to `#5fb0ff` through `:root[data-profit-colours="red-blue"]`; `--color-danger` stays. The choice is stored in `localStorage` under `gw2.profitColours.v1` (`red-green` default, `red-blue`), is not per account, is applied in `main.ts` before the app mounts, and tolerates unusable storage. The switch shows no other text. Visual approval is complete; a future deliberate redesign requires its own Product Owner review.

Ordinary users see their key/connection controls, their account-data age and manual account refresh. Shared-system health uses concise generic labels. Owner-only controls provide detailed diagnostics and global item, recipe and full-TP refresh actions, clearly distinguished from refreshing one account. Do not render privileged details for ordinary users and do not rely on hidden controls for authorization. Admin identity is resolved by the backend as described in `ARCHITECTURE.md`.

For owners, keep each shared dataset's stored count, oldest/newest per-record refresh times
and full-refresh action in the same card. Show synced item counts separately when stored
items include placeholders. The owner "Accounts" box stands beside the account-data card and shows three rows:
"Stored accounts", "Active now (5 min)" and "Active in last 60 min". "Active now" shows the number when
the estimate is complete, "≥ n" when it is a partial or truncated lower bound, and "—" when unavailable
or missing; it stays visible when the stored counts are unavailable. There is no "Application activity" box.
Price freshness belongs in the Trading Post card; keep process-lifetime
reference-check diagnostics secondary and expandable. Do not show an idle full-refresh action
as though the stored dataset itself has never been refreshed. These layouts are approved.

### 3.1 Feedback box and mail overlay (STORY-WEB-476, owner 2026-12-12)

A connected ordinary player (not the owner layout, and not while owner discovery is still `checking`) sees a full-width **Feedback** box below the key and account boxes. Right quarter: a "New message" button, then the player's tickets (bold one-line title with ellipsis, then "{Type} · Open|Closed"; a dot before the title marks a new answer; a deleted ticket is a plain "#7 · Deleted by you|by the operator|(account data removed)" line without title, not clickable; empty state "No messages yet."). Left three quarters: the new-message form (Type, Title max 80, Message 10 rows max 4000, "I'd like a reply in game", the exact consent checkbox text, paperclip "Add screenshot (or paste)", Send) or the selected ticket (facts line "#7 · {Type} · Open|Closed", larger bold title, thread, reply field with 4 rows only while open, "Delete ticket" with a modal `<dialog>`: Cancel / Delete ticket). Send needs consent, title and text (trimmed, non-empty); consent is asked only for a ticket's first message and both checkboxes and the attachments reset after sending. Ctrl+V adds pasted images anywhere in the box (never blocks a text paste); at most 3 screenshots of PNG/JPEG/WebP up to 5 MB, shown as 160×90 cover previews with ×; refusals are shown on the spot. Messages are rendered as text only (`white-space: pre-line`, never `v-html`, no Markdown, URLs are not links); the player's messages are left, the operator's right on a light blue background labelled "Operator"; "{n} screenshot(s) removed by the operator" is a muted system line. Thumbnails come from the account transport as object URLs (revoked on change/unmount) and open in `ScreenshotLightbox`. A 429 of 30 s or less shows "Wait {n} s" on Send; a longer wait is the daily limit notice with the local time and Send stays disabled. Under the box a block with a left accent border names the operator's in-game name (`OPERATOR_GAME_NAME`). The shared parts (`feedback/FeedbackThread.vue`, `FeedbackAttachments.vue`, `feedbackLabels.ts`) are reused by the operator side.

**Mail overlay:** while `GET /api/account/feedback/unread` reports `count > 0`, a small envelope in the highlight colour sits bottom left of the account icon (absolutely positioned, no layout box; the accessible name ends with " · New reply"). The count is read when the session connects, when Account & settings opens and after a ticket is read; there is no polling timer. Delete cached data empties the box and the overlay.

### 3.2 Feedback box, operator side (STORY-WEB-477, owner 2026-12-12)

In the owner layout (not for ordinary players) a full-width box titled "Feedback · {n} new" (plain "Feedback" at 0; n from `GET /api/system/feedback/unread`) follows the owner boxes. Right quarter, left aligned: filter buttons Open | Closed | Deleted | All (default Open, all tickets read once with `status=all` and filtered in the browser; a button shows a dot when it holds unread tickets or unseen tombstones), below them the tickets (bold one-line title with ellipsis, then "{Type} · {date of last message}", a dot for unread). A deleted ticket stays listed as "#7 · Deleted by user|by you|(account data removed)" with its date and no title; selecting it shows only that facts line. Left three quarters, for the selected ticket: one facts line "#7 · {Type} · Open|Closed · Reply in game: **{accountName}** ⧉" (or "No in-game reply"), then the client info; clicking the name copies it and shows "Copied" or "Could not copy" for 2 s. Then the larger bold title and the thread (`FeedbackThread`; the player's messages left, the operator's right on light blue labelled "You", system lines muted, "{n} screenshot(s) removed by you"; text only, no `v-html`, no Markdown, URLs not links). Thumbnails come from the account transport as object URLs and open in `ScreenshotLightbox`; on hover or focus each has a × that swaps in place to "Remove? Yes / No"; "Remove all screenshots" shows while the ticket has images. While the ticket is open: the reply field (placeholder "Reply (paste screenshots here)", 4 rows, max 4000), paperclip, "Close ticket" and Send; a closed ticket shows only "Reopen" and "Delete ticket" (native `<dialog>` confirm). Selecting a ticket marks it read. The account icon's mail overlay (3.1) counts the operator's unread tickets for the owner; there is no polling timer. A 403 on any feedback route withdraws the owner layout.

## 4. Feature pages: automatic stale-data refresh

Bank, Materials and Characters have no manual refresh or saved-reload buttons and no routine last-synchronized/may-be-out-of-date paragraphs. Show saved data immediately and automatically refresh stale relevant sources through the shared task mechanism; retain equipment, the inspected template and inventory throughout. All data pages (Bank, Materials, Characters, Crafting Profit, Crafting Discovery, Ecto Salvage) use the shared `shell/StaleDataStatus.vue` in the page header's actions, top right in the heading row: a green pulsing "Stale data – refreshing…" label (or, while the page loads, a gold `--color-stale` pulsing "Loading…") in a reserved place, and one button reading exactly "Refresh" in the active-tab look (`.button--refresh`), disabled while it runs; it starts the page's existing page-scoped refresh. Mystic Forge uses it too (section 8.1, header status): Refresh reloads the catalogue in the list and re-synchronizes and replans the open recipe. The "no manual refresh buttons" sentence above is superseded by it. On Crafting Discovery the Refresh button always runs the page-scoped account refresh (when a key is retained) and then asks for the calculation again, shown as the refreshing label, while "Loading…" is only for opening the page and changing scope or settings; the Loading label carries the same 2px rim as the refreshing label in its own gold colour. On completion replace the view without resetting the selection or saved protection choices. On failure keep the saved view, mark the failure and link to Account & settings. A failed cached read must preserve the last successful view.

**Late notices go into the header status (owner decision D, 2026-12-12).** A notice that appears after the page has loaded (a failed or running automatic refresh and similar) never renders in the page flow, not even as an empty element, because it would shift the content. It is the header status of `StaleDataStatus` (`failed`, `refreshing` or `loading`; short text, Refresh is the retry) and, for longer text, the `details` slot: a fixed-size box right of the label (always rendered, the width of one lone ⓘ button, so the status place is the same on every page) holds the ⓘ "Status details" popup (`stale-details-trigger`, `stale-details-dialog`). Crafting Profit: the failure line and the freshness lines (`refresh-failed*`, `stale-data-*`) are in the popup while a refresh runs on a pending result and after a failure. Crafting Discovery: `discovery-refresh-notice`. Characters: the "older saved character list" sentence of the visible Equipment or Inventory section (`equipment-older`, `inventory-older`); the status is `loading` while that section is read again, otherwise `failed`. Ecto Salvage: `ecto-tp-refresh-error`, status `failed`. The in-flow `pending` notice of Crafting Profit is result content and stays.

**Newer detail, older list (owner decision, 2026-12-01).** When a selected Crafting Profit result comes back recalculated because its inputs changed since the list was calculated, the page refreshes the whole list automatically, shown with the usual pulsing "Stale data – refreshing…" label; selection, search, filters and sort stay, and the selected row may move in the sort order. The detail shows no explanatory text for this (the old "The data behind the results changed…" paragraph is removed). One such refresh per list generation; it does not repeat while one runs.

Refresh only sources needed by the page: Bank only Bank, Materials only material storage, Characters only character data and required optional detail sources, Crafting only its required calculation sources, Ecto only its required source. Opening Characters must not refresh recipes or materials. Sorting the roster must not fetch details. Account & settings remains the place for manual full-account refresh. Navigation must not duplicate ongoing refreshes or start global catalog work. Product behavior is owned by `DOMAIN_SPEC.md` section 57.

## 5. Public Home and beginner guide

Home is the first main-navigation destination and the default landing at `/home`. Its three
tabs are **About this tool**, **How to use this app** and **GW2 beginner tips**. About this tool
tells the owner's origin story in short paragraphs inside a restrained dark letter panel,
using a readable, locally hosted Handlee face and a personal signature. Use the shared
charcoal surfaces, a thin frame and gold accents; keep the letter narrower than the tab
region and avoid bright parchment or ornamental inset borders. It replaces the
former promotional welcome cards and prominent connect button. There is no separate
Getting started page; Account & settings remains the destination for connecting a GW2 API key.
Keep the introductory story easy to scan.
**How to use this app** explains only what is not obvious in the app (owner rework 2026-12-12): three
chapters, under the heading "Pick your problem" with no intro text: **I need gold now**, **My storage is
full** and **Exclude what I'm saving**. The Forge, Ecto and Discovery pages need no chapter. It uses the
chapter pattern of numbered chapter buttons, one "Open <page> →" link and a Next button.
Chapter 01, "Buy, craft, sell: how to read Crafting Profit", has no steps: an example Calculation box
screenshot (tag "Example in the app", 60 % of the width, soft highlight ring) with three yellow
outlines (sell value, materials, profit), and beside it at the height of each outline one note:
**What you get**, **What you put in**, **What you gain**, separated by fading hairlines. Below it the
Crafting Profit list screenshot ("Example in the app · sorted by Profit") with only the Profit column
outlined, and beside it "Sort by what matters to you" with Sell value, Profit and ROI. On narrow
screens the notes stack under the picture. Chapters 02 and 03 keep three bold steps with the gold bar
and short notes, because they explain the right-click menu; chapter 03 is titled "Exclude items I'm
saving with “Set aside”" and uses the section 1 wording. Screenshots are compressed WebP with reserved
width and height so nothing moves; a missing picture shows a labelled frame of its final size. Outline
positions live in CSS classes (CSP). Step texts name the controls exactly as the app labels them and
change together with those labels. A click on a screenshot opens it enlarged in an in-page dialog over
the dimmed backdrop (section 11 popup rules), never in a new tab.
Above all three tabs, a page-width gold-crafting artwork header carries **Nebet’s GW2
Crafting Tool** in a locally hosted Cinzel display face. Crop the decorative artwork to
a shallow banner and darken it behind the readable title and introduction; keep the
tab content at its existing reading width and adapt the header to narrow screens.
Tab navigation supports Arrow keys, Home/End and visible focus, with
proper tab/panel associations. Home and the footer information pages never require or
restore an account connection merely to read them.

The beginner guide is titled **Gold tips for Guild Wars 2** and has no intro text below the heading
(owner, 2026-12-13). Explain from a player's questions about starting GW2, making gold and using loot;
keep a personal voice and follow the "No over-explaining" rule of the UX guidelines. Do not turn it into
an exhaustive checklist, patronizing instructions or a guaranteed farming-profit guide. Preserve direct
Product Owner text edits when maintaining spelling, spacing and layout. The guide has three chapters:
Unidentified gear & salvaging, Volatile Magic & Crafting Materials, and Wizard’s Vault (Mounts, fights &
fun was removed on 2026-12-13). Chapters 1 and 2 each carry one YouTube link by Guild MM (salvage kits;
Volatile Magic to gold) as a plain outbound link with the YouTube play icon, above "Pro tip" and above
"How I like to gather Volatile Magic"; chapter 1 repeats its video link in the sources footer. Nothing is embedded or loaded from YouTube.

The Wizard’s Vault chapter: the Vault rewards screenshot at full width, then two boxes side by side,
"Sellable gold" and "Crafting value" (not sellable), each with its gold sum, a full-width box with the
bold season total, and a full-width box "Acclaim left over? These two never run out" (Wizard’s Box of
Crafting Materials, Legendary Essence of Luck). Values are shown in gold, not in Acclaim, with the price
date. Below: rows in the How to use K01 style (picture left at about 60 %, short notes right) for the
objective-mode setting and the Laurel Merchant with a small bag-value calculation and a link to the wiki's
Crafting Bag comparison.

In Gear & salvaging, explanatory text sits left and the relevant screenshots form a smaller
right-hand column at desktop widths; stack them on narrow screens. Gear's two screenshots
have no repeated captions underneath. Salvage-kit recommendations include recognizable small
kit images.

The magic/materials chapter pairs its three-step process with the wider vendor screenshot
and its sale notes with a smaller sale screenshot. Its gathering section contains the loot
example and Dragonfall image and ends the chapter. Hide repeated picture captions in this
chapter. The gathering-tools Wiki link uses the shared gold highlight. Present the Dragonfall
waypoint as a linked name plus a separate clickable chat code, with brief copy feedback and
the same hover/focus treatment as Mystic Forge.

Screenshots use compressed local
WebP assets, useful alternative text, intrinsic dimensions, lazy loading and responsive
sources where available. In the beginner guide a screenshot position without an image
renders a labelled frame (dashed border, "Screenshot" and what it shows) only when `guideShotPlans` has a
plan for it, with the plan's width and height (no default size), so nothing moves when the image arrives;
without a plan it renders nothing. No guide plans are open at present.
Essential instructions remain readable without images.

## 5a. Connect: dialog, welcome, welcome-back toast and permissions (STORY-WEB-478)

Only an explicit Connect or Replace key press (`submitDraft`) starts this flow; a restore at page load, a lease renewal or a stale-context recovery never does (their `visitor` value is ignored; a `refreshTaskId` is still followed). The state lives in `account/connectFlow.ts` and renders in `ConnectFlow.vue` in the app root, outside the keyed workspace.

- **Connect dialog** (`connect-dialog`): a native modal opens at once with a spinner and "Checking your key…"; Escape is ignored meanwhile. A refused key closes it, the existing error shows under the input and focus goes to the input. Any other close moves focus to the page heading (`[data-page-heading]`; the trigger was re-created with the workspace, a stated exception to "focus returns to the trigger").
- **Returning player** (`RETURNING_FRESH`/`RETURNING_STALE`): the dialog closes and a toast (`welcome-toast`, `role="status"`, `position: fixed`, just below the site header so the navigation stays usable, no layout shift) reads "Welcome back, {name}", plus " · updating your data" only when a `refreshTaskId` came back. It disappears after 4 s or on dismiss. A missing `visitor` shows neither welcome nor toast.
- **New player** (`NEW`, `welcome-dialog`): title "Welcome, {name}!", a lead ("We're fetching your account data from the GW2 API now. This takes a few minutes the first time – the GW2 API sets the pace.", or "Your data loads when you open a page." without a task) and three icon rows: the header status dot (profit colour setting) = all data is here; data older than the configured max-age (`X-Account-Max-Age-Ms`, whole minutes, never hard-coded; "Old data is fetched again automatically when you come back." while unknown) is fetched again; bank and materials update quickly, character bags can take longer. "Got it", Escape, an outside click and `welcome-close` close it (the checking stage ignores both); loading continues.
- **Refresh task**: the answer's `refreshTaskId` is handed once to the shared sync operations (`follow('ACCOUNT_SYNC', id)`), so the Account data box, header dot and tool pages join it. While it runs, the automatic source refreshes wait (bounded), re-read, and only then trigger. The crafting bootstrap does not wait for it: it reads the saved data first and the screen calculates from it at once while the refresh continues in the background ("Stale data – refreshing…"); only a first-ever sync, where no saved data exists yet, joins the task and shows the bootstrap loading state.
- **Permissions row** (`permissions-row`, key box, below the input, shown while connected): account, inventories, characters, unlocks, progression, wallet, builds with ✓/✗ (and hidden text "granted"/"missing"); tradingpost, guilds and pvp are not shown. Each missing permission adds one line (`permission-missing-<name>`) saying what stays empty; a full key adds none.

## 6. Delete cached data

A connected, GUID-verified account shows **Delete cached data** beside Disconnect. It opens a small native modal over the blurred backdrop ("Delete cached account data?", Cancel / Delete cached data); no inline warning panel. Opening or cancelling sends no request; Escape and backdrop click cancel only while idle; focus starts on the heading, is trapped, and returns to the trigger on cancel or Escape. A `204` answer to `DELETE /api/account/data` (or an `ACCOUNT_DATA_DELETED` answer from any account request, below) clears this GUID's Material Protection record and shadow and its saved Mystic Forge settings and favourites (`gw2.mysticForge.settings.v1.<account ID>`, `gw2.mysticForge.favorites.v1.<account ID>`; other accounts untouched; Disconnect keeps them), runs a local-only reset (no `/session/logout`), signals other same-origin tabs (GUID only) and shows the success notice, closes the modal and moves focus to the API key field. `409 ACCOUNT_WORK_IN_PROGRESS`, network and `5xx` failures keep all local data, announce the failure in the modal and need a fresh confirmation. `ACCOUNT_DATA_DELETED` from any account request resets locally without re-proof or retry; an explicit Connect remains allowed. A `401 SESSION_REQUIRED` or `403 ACCOUNT_ACCESS_DENIED`/`ACCESS_CONTEXT_MISMATCH` answer to the deletion drops the lease and asks for a fresh confirmation ("Your connection needs to be refreshed. Confirm again…").

## 7. Footer and public information pages
 A modest footer in normal document flow links Legal
notice, Privacy and Cookies & browser storage as their own small navigation. Pages use short
headings and bullets within the prose width and never read the account. Render configured
operator/contact/hosting facts; only incomplete local builds show "To be completed" and one
explicit preview notice. Legal notice identifies the independent fan project, ArenaNet/NCSOFT
rights and absence of endorsement, the public GitHub repository, MIT code licence and
contribution/contact links. Privacy and storage copy follow DOMAIN_SPEC §§58–59 and actual
retention/monitoring behavior (the storage page names the Material Protection, Mystic Forge settings and Mystic Forge favourites keys and says Delete cached data clears all three; it also names `gw2.profitColours.v1`, the browser-wide profit colour choice, which Delete cached data does not clear; it also names `gw2.ownerLayout`, the owner-layout hint), including the difference between account-linked data and
anonymity. Do not put private keys in contribution examples. Visiting public pages must not
unmount kept-alive account screens. Home alone is indexable; tool and footer pages retain
noindex metadata. Crawler directives are not access control.


## 8. Mystic Forge destination

Weapon and armor details use independently arranged boxes in a named CSS grid: calculation settings across the top; costs/comparison, owned items used and shopping/acquisition in three columns; recipe tree and dependency-ordered crafting steps below. Keep icons, quantities, Wiki links, unavailable steps and missing currencies readable. Shopping includes non-tradeable requirements; the steps can link to verified acquisition guidance (for example Clover options and the Obsidian merchant) without inventing a guaranteed random yield or adding those hints to calculation totals. An ingredient with no price and no known vendor shows the backend's origin note (for example "Opened from Fractal Weapon Crate") as a Wiki link instead of "?", in the acquisition cell and in the shopping line, and "No longer available" (muted, the note as the link title) when it is discontinued. Owned rows show the backend's consumed quantities and their recipe context; planned crafts are separate. Every Forge detail uses this layout family. Recipes with a variable or reference-only yield (outcome `EXPECTED` or `REFERENCE_RANDOM`) disable Reduce; `EXPECTED` rows show yield and expected-proceeds lines in the costs box instead of the Trading Post comparison, `REFERENCE_RANDOM` rows show only "Output: Random" and no proceeds or margin. Which detail layout a recipe gets follows its recipe depth, not its category: the row's `detailLayout` (`COMPACT`, `COMPACT_WITH_STEP` or `FULL`) decides; `COMPACT` and `COMPACT_WITH_STEP` get the compact detail, `FULL` the full detail. When `detailLayout` is missing (an old cached response), Materials rows get the compact detail and all others the full detail. Tabs, filters, the Materials tier type, the "Crafting material" subtype, and the amount label and default (Materials "Desired output quantity", default 250; others "Amount", default 1) stay by category. The full detail (weapons, armor and every other `FULL` recipe) shows the item summary (rarity-colored name, only applicable cached metadata, Wiki link and Trading Post coin prices; rings and back pieces never show invented damage), the calculation settings, an equal-height costs/owned/shopping row, then the wider material list and slimmer crafting steps. The compact detail (by `detailLayout`) uses a top row of item summary, the one-batch base recipe and compact settings (material price, use own, value own, desired output quantity with the backend's estimated batches) and then the costs, owned and shopping row, with no row below. For `COMPACT_WITH_STEP` (one ingredient needs one crafting stage first, such as Plastic Fangs with the Mystic Salvage Kit) the Crafting steps box takes the place of "Using from your account" in the same grid cell (same grid shape, 30rem height cap with scrolling), with no owned-items box, and the wallet currencies move into Shopping & acquisition after the item lines (needed count, icon, linked name, "N in wallet" or "Wallet balance unknown"; each currency once, no separate missing-currency lines), and vendor purchases already shown as steps are hidden there; for outcome `UNKNOWN_QUANTITY` or `RANDOM_ITEM`, in every category, the amount field is labelled "Batches" (the entered number is the batch count) and the estimated-batches readout is hidden, its settings cell kept as an empty placeholder so the recipe-path slot does not move; `FIXED`, `EXPECTED` and `REFERENCE_RANDOM` keep "Desired output quantity" (Materials) or "Amount"; they have no daily, promotions or reduce controls and no crafting steps, and the browser never sends those hidden choices as anything but CRAFT, No, NO. Owned and TP shopping rows put the location (left) and value or total (right) on the same line; equipment shopping hides vendor purchases already shown as steps, shopping keeps vendor purchases only where no steps are shown (the compact detail without steps). Where the material list is shown (every outcome, full detail only, heading "Full material list ≈" for `EXPECTED`; compact details have none because the Base recipe and Shopping already show the same lines), it is a static compact three-column table; every progress bar (overall, items, currencies) fills right-to-left and exists only with Use own = Yes, otherwise requirements show without bars or percentages.

The six equipment calculation selectors (material price, use own, value own, daily cooldowns, promotions, reduce amount by owned items) plus Amount are functional: a change recalculates only the selected project after the target debounce, the request/answer identity includes the settings, a late answer for other settings or target never paints, and the six choices are shared preferences (stored per verified account in browser localStorage, validated when read, never containing an access key, token or account context) that apply to every recipe and reload and are isolated per account and cleared for that account by Delete cached data (§6; a storage failure while clearing never blocks the deletion); a storage failure is stated honestly rather than hidden. Defaults: instant buy, use own No, value own No, daily Craft, promotions No, reduce No. The recipe-path switch (a dropdown; each option shows what differs and the output per batch) sits at the bottom right of the amount row and keeps target and settings. Every option of the dropdown, and the closed select for the selected path, is coloured with the shared success colour when that path makes a profit and the danger colour when it makes a loss (`POST /api/mystic-forge/path-margins`, fetched with the project request for tiles with two or more paths and sent again only when tile, amount, price mode, daily or promotions change); an unknown or not yet answered path, or a failed request, stays uncoloured with no message. The colours assume Use own = No, which the backend always uses for them; native dropdown lines cannot be coloured by every browser or phone. No browser arithmetic: own-material value, savings and comparison totals are backend facts; unknown stays a dash and a cash-only margin (value own = No) is labelled as excluding own-material value. Reduction help explains No/Yes/Tradable only/Untradable only. Costs use stacked debit/credit rows and separators with the shared red/green treatments. Crafting steps render the backend's aggregated instruction list (`craftingSteps`, from `ForgeCraftingInstructions`): one step per recipe, output, assigned character and status, with summed crafts and direct inputs in dependency order and the root last; the browser derives no quantities from the tree. Steps are only real craft/Forge operations, merchant visits that say where and for which currency, and the estimated Clover attempt; generic Acquire/Trading Post steps are never shown (Shopping lists them).

Top navigation **Mystic Forge** sits between Crafting Discovery and Ecto Salvage. The overview lists only Forge recipes from the public cached catalogue (`GET /api/mystic-forge/recipes`) with a stable Category (All/Weapons/Armor/Materials/Other) / Type / Rarity / Search menu row (Type is always present and disabled when unavailable: weapon kinds, armor weights, Materials T2-T6, Other kinds such as ring, back, gift, miniature) and a search over name, item ID, recipe ID, real item type/subtype ("bow" matches LongBow and ShortBow) and the ingredient names of the recipe's Full material list (so "gift of battle" lists every recipe whose list names it; the list only gets shorter, no marker on the row; a search that is one whole number (a leading minus sign allowed, as Forge recipe IDs are negative) matches only an equal output item ID, recipe ID, ingredient item ID or possible output item ID of a random-item recipe, never a substring, so "123" does not list "1234"); another screen can open the page with an item ID written into the search field through an account-scoped, once-consumed intent that never enters the URL; recipes are grouped per output item (Other also groups same-name same-type variants) after filtering, so an exact ID or rarity opens the matching variant and alternative recipes appear in the detail's path switch. Rows are equal-sized tiles in five columns with a rarity-colored title (full-name tooltip), icon and type/tier/weight; it renders a capped first page of 60 with "Show more"; with a search text (not a single whole number), tiles whose display name (with the look-alike suffix) matches come first (exact name, then name starts with the text, then name contains every search word), all other matches follow in alphabetical order, and "Show more" pages the combined list; filters, search and paging never call the planner. Available Trading Post prices use the shared coin amounts labelled Instant buy and Instant sell (the ask and the bid price); an unavailable quote is omitted from the tile rather than repeated as boilerplate, never shown as zero. Reference-only Mystic Clover rows show no guaranteed output. Opening a row shows a full-width project (`POST /api/mystic-forge/project`, account scoped, one recipe and target, no Max buy) with an amount field (default 1; Materials default to a desired output of 250 with the backend's estimated batches shown beside it; a `FIXED` or `EXPECTED` row whose `largestForgeNeed` is set starts with that count, the largest count any Forge recipe needs of the item, in every category; other outcomes count batches and keep the default), debounced and never posting an empty draft, the full hierarchical how-to including locked ordinary steps, known gold cost with unpriced items, currencies (wallet unknown is stated, not 0), shopping lines and backend economics (conditional margin, signed colors). Late answers for an earlier target, selection or deactivation are discarded; Back keeps filters, search, scroll and focuses the opened row. Outstanding source work is reread a bounded number of times. On first use a keyless project answer reporting `CREDENTIAL_REQUIRED`, or an answer that has a result but reports a stale or missing account source, starts the existing keyed account-data refresh, repeats it at most once more if the reread answer is still stale, follows each task a bounded number of times and rereads only the selected project; a failed, timed-out or exhausted refresh shows the header status "failed" (8.1). While the catalogue reports `completing`, it is reread a bounded number of times; the pending price refresh shows as the header status "refreshing". When late metadata changes the effective settings of the open recipe (an uncached row becoming a compact-detail row), the project is replanned once, keeping selection, target and preferences.

Recipe path switch labels (`pathLabel`, issue #839): the backend groups recipes into the same tile as the page (name, plus type for Other; mirrors `itemGroup` in `frontend/src/forge/useMysticForge.ts`). When a tile's recipes have different outputs, the label starts with what tells all outputs apart (the first of weight class, rarity (shown by the page, so no backend text), item level (else the "(level N)" of the page title), stat names, else the suffix of the wiki page title in its last parentheses when it is not part of the item name and tells the outputs apart ("(level 5)" reads "Level 5", any other suffix starts with a capital letter, one output may have none), else "Variant A", "Variant B" by output item id; an id is never shown) followed by " · " and the differing ingredients (an ingredient without a name reads "unknown item"; when that keeps the labels apart, only the two with the largest counts are named, in recipe order, followed by "+n more", e.g. "A + B +2 more"); a same-name ingredient reads "from name" (a stat change), and a tile with one recipe has no label. `pathLabel` is at most 40 characters: a longer label is cut at a word boundary and ends with "…", unless that would make two paths of one item look the same. Every row also carries `pathTitle`, the same text with all differing ingredients and no cut (null exactly when `pathLabel` is null), for a later tooltip. Counts that do not tell paths apart are left out (recipes with the same shared ingredients form a group; when the varying ingredients of a group all have one count, that count is not shown), and two names are shortened (Glob of Ectoplasm → "Ectos", written "5 Ectos"; Pile of Crystalline Dust → "Crystalline Dust"), so Amalgamated Gemstone reads "Crystalline Dust + Crest of the Assassin" and "5 Ectos + Crest of the Assassin".

### 8.1 Forge catalogue: uncertain recipes (theme [Forge catalogue](ideas/FORGE_CATALOGUE.md), owner 2026-12-06)

In the Forge, naming every ingredient matters more than its price. Uncertain recipes are shown with what is known and marked; they are never hidden.

- **AC-FC-UI-1 Random quantity (amount formats, STORY-WEB-468).** An `EXPECTED` row follows its `meanSource` and `expectedAmounts`; each amount shows a small ⚠ with the hover text "Random output quantity" (same colour and size as the unvalued-material ⚠ of Crafting Profit; no `tabindex` in the tile, because a button holds no focusable content). Detail "Output per batch" / tile "… per batch" / recipe path select:
  - `DISCRETE` without chances: "{normal} or {rare} (rare)", e.g. "10 or 25 (rare)", with no "calculated with" line (the normal amount is calculated); tile "10 or 25 per batch"; path "→ 10 each".
  - `DISCRETE` with chances: "{a}, {b} or {c}" and below it "calculated with ≈{mean}" (at most 2 decimals, no trailing zeros: 3.6); tile and path "≈3.6".
  - `TYPICAL`: "≈{count}", no range and no "calculated with"; tile "≈45 per batch".
  - Tile span: when the recipes of one tile (all its paths) give different amounts, the tile reads "{min}–{max} per batch" over every recipe's counts (`expectedAmounts`, else `outputCount` for `FIXED`, else `outputCount` to `expectedMax`), e.g. "1–25 per batch"; the ⚠ shows when any recipe of the tile is not `FIXED`. If any recipe has no count (`UNKNOWN_QUANTITY`, `RANDOM_ITEM`, reference, no `expectedMax`) or all counts agree, the tile keeps its own format. The detail shows the selected path.
  - `WIKI`, `MIDPOINT` or no `expectedAmounts`: the range (e.g. "1–7") and "calculated with ≈{mean}", tile "≈{mean} per batch".
  The ⚠ note stays for every non-fixed amount; values derived from the mean keep their "≈" without a ⚠.
- **AC-FC-UI-2 Random quantity without numbers.** An `UNKNOWN_QUANTITY` tile reads "? per batch" followed by the ⚠ and shows no prices (the backend sends none). The detail reads "?" followed by a link "Wiki" to the project's recipe page `wikiUrl` (new tab, `rel="noopener"`) and the ⚠; without a project `wikiUrl` it shows "?" without a link. No 0, no dash, and no proceeds, fees, margin, guaranteed-output or comparison lines; all ingredients stay listed (REQ-FC-8). The link sits in the detail only because the tile is a button.
- **AC-FC-UI-3 Random item.** The output reads "One of several items ⚠" (hover "Random output"). The detail lists each possible item with icon, name and, when known, its chance; the tile has no link and shows no prices, and the chance is shown only when known. Value "?" with the wiki link unless the backend gives a value.
- **AC-FC-UI-4 Category ingredient.** The material list (at the end of the recipe's material lines, and in the Base recipe box of Materials recipes) and the shopping list name it as "1 Ascended scepter (any)" with a wiki link; its price is "?" and a missing remainder is never offered as a Trading Post purchase. The crafting steps do not name it. Owned items that cover it are listed under "Using from your account" like other owned items.
- **AC-FC-UI-6 Header status (owner 2026-12-07).** The Forge shows the shared `StaleDataStatus` in the page header, in the list and in the detail at the same place; the detail's "← All Mystic Forge recipes" stands between its label and Refresh. It is the page's only status and only Retry/Refresh control; no status line or Retry button stands in the page body. State: `failed` when the catalogue fails or its bounded completion stalls (list and detail), the account refresh fails or stalls, the project request fails, or the item summary's price refresh fails (detail); else `refreshing` while the account data or a pending Trading Post price refresh is being synchronized, or while the catalogue is still completing (list and detail); else `loading` while the catalogue loads or the project is planned; else `idle`. Refresh reloads the catalogue (list) or runs the account refresh and replan (detail). `project.incompleteReason` stays in the body; `project.note` is not rendered.
- **AC-FC-UI-7 Unknown item data.** An item without a name shows "?" (never "Item 123"), without an icon the placeholder icon, and the wiki link only where the row has one.
- **AC-FC-UI-5 Search.** The ingredient search (section 8 above) also matches category ingredient text and every possible output of a random-item recipe; every recipe that names a searched ingredient is listed.
- **AC-FC-UI-8 Material list, shopping and craft line (STORY-WEB-468).** The full detail always shows the "Full material list" box from `project.recipeTree`, for every outcome; for `EXPECTED` the heading reads "Full material list ≈" because the batch count is estimated. A shopping line without a price shows no source text (no "Acquisition needed"); the row keeps its shape. On a compact page, the Base recipe line and the owned line of an ingredient that the plan crafts with an ordinary recipe (`tree.children[].craftInfo`, matched by item id, first match) show one short line: UNLOCKED/UNKNOWN "Craft with {disciplines joined by ' / '}", DISCOVER "Discover with {disciplines}", RECIPE_SHEET "Recipe sheet needed". The full page shows none (Crafting steps cover it).
- **AC-FC-UI-10 Acquisition cell.** In the Forge recipe table (`ForgeRecipeTable`), a leaf without a recipe whose `acquisition` has entries shows them in one cell that spans all empty columns to its right (a leaf in the first column spans two, a leaf in the second spans one) instead of empty cells; a leaf in the material column has no empty column and shows none. A leaf without entries whose item is a `TRADING_POST` line with a unit price in the unfiltered `project.shopping` shows "Trading Post" and that unit price (`formatCopper`) in the same spanning cell; without a price the cell stays empty. In Steps and Shopping, a catalogue vendor purchase without a verified merchant shows the vendor name (one entry) or "Various vendors" linked to the item's wiki page (several) from the project's `recipeTree`, and "Merchant" only when no entries are known; verified merchants are unchanged. Entries stack in the backend's order, all links open the wiki in a new tab: `ACHIEVEMENT` category icon, linked category and achievement name, "Requires" with icon, count and link, "Unlocked after completing" with icon and link; `VENDOR` icon, count and linked currency, preceded by the vendor's name linked to its page when there is exactly one `VENDOR` entry; several `VENDOR` entries become one line at the first one's position, "Various vendors" linked to the item's wiki page (plain text without a URL) plus the cost parts of the first coin-only vendor entry (else the first entry); `CRAFTING` discipline icons and "{level} crafting"; `OTHER` "?" and the wiki link. No explanation text. Icons load lazily in a fixed 20 px box; a missing or failed icon leaves the empty box. The cell is display only: quantities, "x / y" progress, totals and shopping stay in the leaf's own cell and unchanged. The existing rowspan grouping of the table is kept; no other merge is added.
- **AC-FC-UI-9 Look-alike names (STORY-WEB-469).** (1) When two or more tiles of the catalogue share a name, each gets "(from {ingredient})": the ingredient most of its recipes use and no other same-name tile's recipe uses ("Amalgamated Gemstone (from Glob of Ectoplasm)"); without one, its category name ("(Materials)", "(Other)"); when that would not tell the tiles apart, no suffix. It is computed from all catalogue rows (never from the filter) and is the same in the tile, the detail heading and the search result. (2) An ingredient line (Base recipe, material list, Shopping, Using from your account, Crafting steps) whose name equals the output's name but whose item id differs shows its rarity, "Mistforged Glorious Hero's Pauldrons (Ascended)"; with equal rarity it shows the "(…)" suffix of the catalogue page that makes that item, else it stays unchanged. (3) When the output has VENDOR entries in `project.outputAcquisition`, the item summary shows one line without price: "Also sold by {vendor}" (linked) for one vendor, "Also sold by various vendors" (linked to the output's wiki page) for two or more distinct vendor names; none, no line.

### 8.2 Forge favorites (owner 2026-12-07)

Players keep a favorites list of Mystic Forge items, stored only in the browser per GW2 account (`gw2.mysticForge.favorites.v1.<accountId>`, a JSON array of output item ids), next to the Forge settings. Without an account id the list lives in memory for the visit.

- **Star.** Every recipe card has a star button in its top-right corner, a sibling of the card button (no nested buttons): ☆ empty, ★ filled in gold. It has the accessible name "Add to favorites" / "Remove from favorites" and `aria-pressed`; a click toggles it and does not open the card. Place and size are fixed, so toggling shifts nothing; the card header reserves the star's width so the name never runs under it. A favorite is the output item: a card shows ★ when any recipe of its group is a favorite, and removing it removes the whole group.
- **Category.** The Category dropdown has "★ Favorites (n)" directly below "All". It lists only favorite items; search and the Rarity filter work as in any category and Type reads "Not applicable". n counts the favorites that exist in the loaded catalogue (the stored ids before it loads); ids no longer in the catalogue are ignored. With no favorites the list reads "No favorites yet. Click ☆ on a recipe." instead of "No matching recipes." and offers no "hidden by filters" button.
- **Unavailable storage.** If favorites cannot be read or saved, they are kept for the visit and the existing notice "Settings are kept for this visit; browser storage is unavailable." appears; there is no second notice.
- **Detail star.** The item name in the Forge detail view is followed by the same star, with the same name, `aria-pressed`, fixed size and shared favorites state as the card.

## 9. Crafting Profit order book

Theme [Order Book](archive/ideas/ORDER_BOOK.md); domain rules in DOMAIN_SPEC section 20.1.

Owner review 2026-12-01: players do not know the word "order book". Visible text says "Trading Post
prices" instead; the word "order book" appears nowhere on the page.

- **AC-OB-UI-1 Craft count.** When the planned count is lower than the possible count, the count cell
  reads "8 of 250"; otherwise the count alone, as today. A loss row (DOMAIN_SPEC AC-OB-5) shows the count
  it can make, never "0 of …". The column width is reserved for the longer form, so rows do not shift.
- **AC-OB-UI-2 About TP prices.** Where the red "TP price warning" button was, Crafting Profit shows a
  button "About TP prices" with the same shape, size and placement, coloured gold (the app's gold/accent
  token), not red. It opens a dialog like the old one (same dialog pattern, focus return, Close button):
  owner-approved content (2026-12-01), in this order:
  - Heading "About TP prices" in gold.
  - "Our calculations use the Trading Post order book: every price and how many items are offered at it."
  - An example block, set off (slightly darker background, gold left border), lines stacked, results
    right-aligned, amounts in the page's usual coin format:
    - "Example: you need 10 Silk Scraps"
    - "Best price  10 × 1s  = 10s" (coins without a zero copper part: "1s", not "1s 0c"; owner 2026-12-02) (normal text, the 10s muted)
    - "But only 3 are offered at 1s, the rest costs 2s:" (italic)
    - "Real cost  3 × 1s + 7 × 2s  = 17s" (bold, the 17s in gold)
  - "So Crafting Profit only plans as many crafts as stay profitable at real prices."
  - Close button. Normal text colour throughout, no red.
  No other note in the list. In the selected result, total sell value, bought materials and profit carry
  **no** extra label; unit prices keep their current labels.
- **AC-OB-UI-3 Count and reason in the selected result.** The "No. craftable Items" value reads like the
  list: "70 of 250" when fewer are planned than possible (in items: planned and possible crafts times the
  output count). Directly below it, across the full width of the calculation, in normal body text (not
  the grey meta style, not a link, not clickable), one short line names the reason:
  - `LOSS`: "Craft 71 would lower the total profit"
  - `NO_GAIN`: "More crafts add no profit"
  - `MARKET`: "Trading Post runs out of <item>"
  - `BUDGET`: "Max buy reached"
  A loss row (total profit 0 or less) shows **no** line: the red total already says it. The line exists
  only for a row that has one. The old line under the calculation is removed. Owner rule: no text that
  repeats what a number already shows.
- **AC-OB-UI-4 Loading.** A `LOADING` row shows a small "checking prices" marker in a space reserved in
  every row; the list updates by itself when the prices arrive (the sort order may change once). An
  `UNAVAILABLE` row shows "best offer only" in the selected result.
- **AC-OB-UI-5 Trading Post warning.** Crafting Profit no longer shows the red "TP price warning"; the
  gold "About TP prices" button of AC-OB-UI-2 replaces it. Discovery, Mystic Forge and Ecto Salvage keep
  their warning text inside the dialog, but their button also reads "About TP prices" in the info-button
  style and sits in the results title row (section 11).
- **AC-OB-UI-6 How-to.** Owner decision 2026-12-06: the gold chapter has no order-book side note any more;
  it lists three ways to use Crafting Profit (only own materials, own materials plus buying, only buying),
  the settings box as a small picture, and the sort hint "Sell value / Profit / ROI". The old best-offer
  note stays gone.
- **AC-OB-UI-7 Profit filter.** The display filter is labelled "Hide profit ≤ 0" and hides a row whose
  profit per craft **or** total profit is 0 or less (the active-filter text reads "hiding a profit of 0 or
  less"). So a loss row is listed only when the player turns the filter off; the filter is never bypassed.
- **AC-OB-UI-8 Not tradeable output (owner decision, 2026-12-06).** A row with `outputTradeable === false`
  shows an unknown value, not a loss, in Crafting Profit and Crafting Discovery. List: Sell value "?", ROI
  "?", Profit as the amount without minus sign in muted grey followed by a "*" whose hover/focus text is
  "Item not tradeable". Discovery has no amount for these rows, so there Sell value, Profit and ROI all show
  "?" (Profit with the "*"). Sorting by Profit, ROI or Sell value places these rows as if their value were
  just above 0: between the gains and the rows with 0 or a loss, in both directions, never at the bottom.
  "Hide profit ≤ 0" does not hide them. Detail: Total sell value "?"; "Profit before TP fees" and "Profit
  after 15% TP fees" show the amount without minus sign in grey followed by " *" (Discovery: "? *"), and one
  line "* Item not tradeable" follows the calculation. The crafting tree and "Materials still to buy" are
  unchanged. Tradeable rows are unchanged.

## 10. Result lists: hidden by filters

Owner decision, 2026-12-01. Every result list with display filters (Crafting Profit, Crafting Discovery, Mystic Forge) shows, at the end of the list and only while its display filters actually hide at least one result that the search would otherwise list, one line: "N hidden by filters" with a button "Show them". The button switches off exactly the display filters that hide something; the search, the calculation settings and the other filters stay. When the list is otherwise empty, this line is what the player sees instead of an empty list.

## 11. Page frame, header buttons and popups (owner decisions, 2026-12-02)

- **Page width.** Every page (tools, Bank, Materials, Characters, Account & settings) uses one shared
  maximum content width of 1440px (owner decision 2026-12-03; 1600px was too wide) with the same left edge, so the page title never jumps
  between pages. Bank and Materials: the title row takes that width; the item grids stay centred at
  their natural width, never pulled left (section 1).
- **No intro sentences.** Tool pages have no introductory sentence under the title (Discovery, Mystic
  Forge and Ecto Salvage lose theirs). Explanations live in the info popups.
- **Type scale.** One site-wide scale, defined once as shared tokens/classes and used everywhere; pages
  set no font sizes of their own: page title (H1), box title (small caps, the Crafting Profit
  "CALCULATION" style), sub-title inside a box (for example "Salvage tool"), body text, notes (small,
  muted). Ecto Salvage: "Calculation controls" becomes the box title "CALCULATION", "Ecto Salvage
  Result" becomes "RESULT".
- **Results title row (owner decisions, 2026-12-02 and 2026-12-03).** Every page with a Refresh or an
  info button (Bank, Materials, Characters, Crafting Profit, Crafting Discovery, Mystic Forge, Ecto
  Salvage) has one title row: the page title on the left, the buttons on the right **in the same row**,
  never below it or elsewhere on the page. From the right edge: a **fixed-width info place** holding
  the page's info buttons (About TP prices, About setting aside, Details for nerds), sized for the
  widest set any page uses and reserved even when a page has none; a small gap; **Refresh**; then
  **Back** where the page has one. So Refresh stands at exactly the same position on every page,
  whatever info button follows it. The stale/loading label of section 4 sits left of these buttons in
  its reserved place. Nothing in the row shifts when a label appears. Characters' Refresh moves from
  below the sort selector into this row.
- **Action vs. info buttons.** Back and Refresh are actions: the existing thick yellow-bordered
  `.button--refresh` look. Info buttons (About TP prices, About setting aside, Details for nerds) have the
  same height, a thin border and gold text that never takes the action colour. They open a dialog and
  change nothing.
  A **lone (i)** (an (i) button with no text beside the glyph: Expert mode, "includes selling from your
  stock", the hover hint such as "Hide recipes not allowed" and Ecto Salvage, "Exclude set-aside items")
  has one look everywhere (`.button--info-lone`): only the gold ⓘ glyph, no border, no background, no box.
  The focus ring shows on keyboard focus only (`:focus-visible`), never after a mouse click. Buttons with
  text keep the thin border.
 Every dialog, (i) hover/focus panel and info panel closes on Escape and on a click
  outside it (on the page or on the dimmed backdrop); focus returns to its trigger. A click inside
  never closes it. Dialogs that confirm a destructive action keep their own rules (section 6).
- **Account icon.** Account & settings leaves the tab row. At the right end of the top navigation, a person
  icon (own simple SVG, no third-party artwork) links to the same Account & settings page. No account name
  beside it (owner decision, 2026-12-03: too wide); the icon is a little larger instead, and the account
  name is its tooltip and accessible name. A small status dot on the icon: green = account data current, gold pulsing =
  refresh running, red = problem (for example an invalid key or a failed refresh). Without a key the
  icon reads "Connect". The page itself is unchanged apart from the frame rules above; its idle
  "Not started" pill is not shown (only Running / Problem / OK).
- **Crafting Profit and Crafting Discovery list controls.** The list heading ("Opportunities" /
  "Discoverable recipes") is gone. The two boxes above the list are CALCULATION (left) and DISPLAYED
  RESULTS (right); the list controls live at the foot of DISPLAYED RESULTS as two lines. Line 1:
  `Show [250]  ☐ Show all`. Line 2: "451 of 3,616 recipes match the filters" (matching count of
  calculated count; "recipe" in the singular when 1). The scope and the "Showing N" count are not
  repeated because the controls show them. Line 2 has its height reserved from the first render and
  keeps it in every state. While the shown list is recalculated or refreshed, the last counts stay and pulse with the refresh status chip's animation (no pulsing under `prefers-reduced-motion: reduce`); the new counts then show static. While no result is shown (first load, request error, empty result), the text is hidden and the space kept. The result table and the SELECTED
  RESULT panel start directly below the two boxes at the same top edge. Discovery's CALCULATION box
  holds the "Character / discipline" selector and one "Prices" dropdown with exactly two options,
  "Best case – listing" and "Worst case – instant" (default); its DISPLAYED RESULTS box holds
  Search, the checkbox "Only with owned materials" (unchecked by default; a display filter that counts
  for "N hidden by filters" / "Show them") and the two lines. The Discovery table's columns are
  Recipe | Level | Materials | Sell value | Profit | ROI; ROI is a whole percent ("27 %"), negative in the
  loss colour of Profit, and a value of "—" sorts after every valued row in both directions.
- **Shared result-list table (owner decision, 2026-12-05).** Crafting Profit and Crafting Discovery
  build their tables from the same parts (`MarketTableHead`, `MarketRecipeCell`, `MarketMoneyCells`,
  `marketTable.ts`, `marketTable.css`), so both end in the same four money columns **Materials | Sell
  value | Profit | ROI**, with the same number format, the same loss colour for a negative Profit or
  ROI, and the same sorting: a row with no value ("—") sorts after every valued row in both
  directions, and numeric columns open highest first. Only the leading columns differ. **Crafting
  Profit's table columns** are Recipe | Disciplines | Craftable | Materials | Sell value | Profit | ROI.
  Materials, Sell value and Profit carry the note "all crafts"; every amount counts all crafts. The
  former "Own materials (cost, per craft)" and "Profit (per craft)" columns are gone, "Total sell
  value" is "Sell value" and "Total profit" is "Profit". ROI is Profit ÷ Materials as a whole percent
  ("106 %"), "—" when Materials is 0 or a value is unknown. The default sort is Profit, highest first.
  **Alignment and stacking (2026-12-05):** in both tables every header and every value is
  left-aligned, numbers included; a longer entry makes its row taller, never its column wider. Profit's
  Disciplines cell lists each discipline on its own line, without a comma ("Mystic Forge" is one line).
  An unvalued material shows only a small warning-colored "⚠" directly after the Materials amount on the
  same line (hover/focus text "A material has no TP Price"; Discovery shows "— ⚠"). The detail note
  under "Profit after 15% TP fees" reads "A material has no TP Price (⚠ below)". In the resolution tree
  such a node shows "⚠" right after the item name and "?" for both "Value per item" and "Total value for
  N items". An amount and its "≈"/"*" markers stay on one line. Discovery's Level header carries no note.
  The SELECTED RESULT "Calculation" box (Crafting Profit and Crafting Discovery; owner decision
  2026-12-05) reads, in this order: Crafting Profit: "Average instant sell ⓘ" (or "Average listing sell ⓘ",
  "Average sell ⓘ" before settings are known) with the average sell price per item, so average × count = total can be
  checked by eye; "—" when unknown; the lone (i) opens the "About TP prices" dialog (same component and text as the page
  title row). Crafting Discovery: "Price 1 item (Instant sell)" (or "(Listing sell)"). Then "No. craftable
  Items" (Profit only; a Discovery result is one craft), a rule, "Total sell value" (green, bold), a
  rule, "Own materials", "Bought materials" (red), "All materials" (red, bold; the sum), a rule,
  and "Profit after 15% TP fees" (bold, green or red by sign). Directly above it both panels show "Profit before TP fees" (smaller, grey, signed, "—" when the
  backend sends none; it is never computed in the browser). When the Profit detail response has a non-empty
  `sellFromStock` (Expert mode), a block directly below the profit line shows "includes selling from your
  stock" with an (i), the total in gold, and one smaller grey line per item (name or "Item <id>", quantity
  as "3 × 250 + 20", value after the 15% TP fee, no icons); the (i) explains that the amount is already
  included in the profit and that the values are after the 15% TP fee. The block arrives with the detail
  response and is absent for an empty list. Research Notes rows, the estimate
  and warnings keep their place. An output without a Trading Post price shows "—" and a "Not available
  on TP" wiki link in the Price row. There is no separate "Trading Post price / item" section. Discovery
  takes every figure from its personal resolution row, its price label and value from the page's Prices
  setting (Worst case: Instant sell, Best case: Listing sell), and shows "—" while that row loads.
- **Stock-sale marker.** In the Crafting Profit table, behind the recipe name of every row with
  `includesStockSale === true` (Expert mode), a lone (i) shows on hover and keyboard focus exactly
  "More profit by selling some of your materials". It sits inline after the name button inside the
  name cell without changing row height or column widths; clicking it does not select the row.
  Discovery has none.
- **Hide recipes not allowed.** The display filter gets an (i): "Recipes you can't craft yet: not
  learned, or no character has the discipline at the required level."
- **Crafting Discovery, no character with a discipline:** "No character has a crafting discipline
  yet." (replaces the longer text).
- **Ecto Salvage.** The paragraphs "Already own the Ectos? …" and "Ectos are rounded up …" move behind
  an (i) beside the price choice and beside the Luck table respectively.
- **Details for nerds.** Crafting Profit, Crafting Discovery, Mystic Forge and Ecto Salvage get a
  labelled info button **Details for nerds** (`.button--info`, accessible name "Details for nerds";
  hooks `nerds-trigger`, `nerds-dialog`, `nerds-close`). It stands in the title row's info place
  directly right of the page's existing info button (About TP prices, or the TP price disclaimer on
  Discovery and Forge) and shows always, also before a result exists, so nothing shifts when the TP
  button appears. The info place is 22rem wide from 1024px up on every page alike (below that, 11rem at every width, and the two buttons stack inside it, so the info button appearing moves nothing on phones), so every action stays reachable at 390px. The button opens the
  shared `InfoDialog`: dimmed backdrop, as tall as the window minus a small margin with the content
  scrolling inside, 686px wide (10 Bank tiles of 60px with 4px gaps plus padding), never wider than the
  window. It opens with focus on its heading, so a long dialog starts at the top. Heading "Details for nerds · <page name>"; ONE column; each keyword is a bold line followed by
  its bullets as a list; Close at the bottom. The texts live in `shell/nerdsTexts.ts`, are
  owner-reviewed per page and cover every rule the page's calculation applies; the nightly drift check
  compares them with the code.

## 12. Owner decisions of 2026-12-03

- **Character + discipline selector (Crafting Discovery and Crafting Profit).** One shared dropdown
  (own list component with keyboard use, Escape and outside-click closing, not the native select) whose
  entries are aligned columns: discipline, level, character name (names start at the same place), then
  "(active)" for a discipline the character has active. An inactive discipline is shown slightly dimmed,
  like the game, and stays selectable. Profit's "All" and discipline-only entries keep their meaning.
- **Crafting Discovery detail position.** The detail panel starts level with the top of the result list,
  exactly as on Crafting Profit, not attached to the top of the page.
- **Crafting Discovery, nothing to discover.** When the selected character has no undiscovered recipe up
  to its level in that discipline, the list says "Nothing left to discover up to level <rating>." instead
  of an empty table.
- **Ecto Salvage order book.** The red TP price warning is replaced by the gold **About TP prices** info
  button of section 9 (same dialog, with an Ecto example instead of the crafting one: buying 500 Ectos
  takes the cheapest listings first, so the average price per Ecto is higher than the best price). No
  "best amount" hint on the page (owner: no meaningful optimum for Luck).
- **Character builds.** Opening a character's build shows the stored build at once, even when it is
  old, with the stale label; only a character without any stored build shows "Loading…". The refresh
  fetches the shown character first.

**Crafting bootstrap (STORY-WEB-490).** While the crafting bootstrap runs (only until saved data can be read, or a first-ever sync completes — never for a refresh of existing data), Crafting Profit and Crafting Discovery are mounted in their final frame: the controls panel is inert and already holds both settings areas and the Calculate button (placeholder values until the first answer, so it has its final height at every width), the results area shows its normal loading notice, the header status is `loading` ("Loading…") with Refresh disabled, and no calculation is requested. When the bootstrap ends the screen asks once, so nothing above or around the results moves. `.results-split` reserves a minimum height of one viewport (a minimum only, never clipping), so the footer stays below the fold while results load and does not jump when they arrive. There is no separate in-flow "Loading crafting data…" line; a bootstrap failure still shows the message with "Try again".
