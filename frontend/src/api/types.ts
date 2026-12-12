/**
 * TypeScript shapes of the backend HTTP transport records the browser client uses
 * (`docs/ARCHITECTURE.md` sections 6 and 7).
 *
 * These describe transport data only. They are not a second implementation of a domain rule, and
 * they do not validate what the backend actually sent — static types never do.
 * Every value here is produced by the backend and only displayed here.
 */

/** Raw trading-post quote pass-through; either side is null when the item is unquoted. */
export interface TradingPostQuote {
  buyUnitCopper: number | null
  sellUnitCopper: number | null
}

/** A material the calculation still needs. `itemName` is null when the item is not in the loaded set. */
export interface MissingItem {
  itemId: number
  itemName: string | null
  quantity: number
  price: TradingPostQuote | null
  /** Acquisition price selected by the calculation's settings; null when unavailable. */
  purchaseUnitPriceCopper: number | null
  /** Authoritative quantity times selected acquisition price; null when unavailable. */
  totalPurchaseCostCopper: number | null
  /** This application's image URL for the material, or null when there is no accepted source. */
  iconUrl: string | null
}

/**
 * One visible recipe and its calculation result.
 *
 * Every result-derived field is null when `resultAvailable` is false; the recipe is still reported
 * rather than dropped, and a null must never be displayed as zero (DOMAIN_SPEC 21).
 */
export interface CraftingRow {
  recipeId: number
  outputItemId: number
  /** Null when the output item is not in the backend's loaded item set (`web.CraftingRowMapper`). */
  outputName: string | null
  outputCount: number
  disciplines: string
  minRating: number
  resultAvailable: boolean
  craftableCount: number | null
  buyCostCopper: number | null
  matsSellValueCopper: number | null
  /** Total opportunity value of owned materials consumed across the counted crafts. */
  totalMatsSellValueCopper: number | null
  revenueCopper: number | null
  profitCopper: number | null
  /**
   * The domain's authoritative total sell value for `craftableCount` crafts: what everything those
   * crafts produce is worth on the Trading Post, output quantity already included and no selling fee
   * deducted (`DOMAIN_SPEC.md` 2.1.1/25). Displayed and sorted as supplied, never derived here from
   * `revenueCopper × craftableCount`.
   */
  totalSellValueCopper: number | null
  /** `totalSellValueCopper` per output item sold, rounded to the copper; null when unknown. Supplied by the backend. */
  averageSellUnitCopper?: number | null
  /** The domain's authoritative total profit. Displayed and sorted as supplied, never recomputed. */
  totalProfitCopper: number | null
  /** `totalProfitCopper` plus the Trading Post fee on the total sell value; null when unknown or from an older backend. */
  totalProfitBeforeFeeCopper?: number | null
  /** Profit ÷ materials in whole percent; null when materials are 0 or the profit or materials are unknown. */
  roiPercent?: number | null
  /** Input value of all crafts: owned materials plus bought materials (Discovery: of one attempt). Null when unknown. */
  totalMaterialsCopper?: number | null
  /** false when the output is account bound and cannot be sold on the Trading Post (sell value unknown). */
  outputTradeable?: boolean
  /** true when Expert mode is on and the row's plan sells owned materials (detail `sellFromStock` is non-empty). */
  includesStockSale?: boolean
  /** A `craft.BlockedReason` name; `NONE` when not blocked. */
  blockedReason: string | null
  outputPrice: TradingPostQuote | null
  missingToBuy: MissingItem[] | null
  missingToBuyOne: MissingItem[] | null
  /** Names of this recipe's direct ingredients; flat search metadata, not a resolution tree. */
  ingredientNames?: string[]
  /**
   * This application's image URL for the recipe's *output item* (a recipe has no icon of its own), or
   * null when the backend has no accepted source for it. Display metadata only: a missing icon says
   * nothing about craftability or any economic value.
   */
  iconUrl: string | null
  /**
   * True when an owned sellable input had no Trading Post value, crafting cost or vendor value
   * (DOMAIN_SPEC.md 11.2): its cost was counted as 0 only because it could not be valued, so the
   * profit shown is not a confident figure.
   */
  unvaluedOwnedInput?: boolean
  /** Exact unpriced currency spending; absent/null for item-only recipes. */
  currencyCosts?: CurrencyCosts | null
  /** Mystic Forge source / estimated-economics metadata; absent for ordinary rows. Backend values only. */
  expectedYield?: ExpectedYield | null
  /** Order-book depth outcome (DOMAIN_SPEC.md 20.1); display is a later story. Backend values only. */
  orderBook?: OrderBookInfo | null
}

export interface OrderBookInfo {
  state: 'APPLIED' | 'LOADING' | 'UNAVAILABLE' | 'NOT_NEEDED'
  /** The following are present only when `APPLIED`; the row's craft count is then `plannedCount`. */
  plannedCount?: number | null
  possibleCount?: number | null
  totalBuyCostCopper?: number | null
  totalSellValueCopper?: number | null
  totalProfitCopper?: number | null
  stopReason?: 'PLAN' | 'MARKET' | 'BUDGET' | 'LOSS' | 'NO_GAIN' | null
  lossPoint?: number | null
  limitingItemId?: number | null
  /**
   * A digest of the versions of exactly the books this row needed (empty when none). Sent back with the detail
   * request as `basedOnOrderBookVersion`; never displayed or interpreted.
   */
  booksVersion?: string
}

/**
 * Backend-computed Forge hint. `expectedOutputPerCraft` is an exact decimal mean (string); `minOutput` is the
 * only guaranteed quantity and min/max are bounds, not a mean. `estimated` also marks a parent whose route merely
 * uses such a step. Never recompute or scale these on the client.
 */
export interface ExpectedYield {
  source: string | null
  estimated: boolean
  expectedOutputPerCraft: string | null
  minOutput: number | null
  maxOutput: number | null
  expectedSellableUnitsTotal: string | null
  guaranteedSellableUnitsTotal: number | null
  reusedSeedUnits: number
}

export interface CurrencyCost {
  currencyId: number
  name: string
  perCraft: number
  total: number
}

export interface CurrencyCosts {
  /** KNOWN, or UNKNOWN when no wallet balance is available (never zero, never unlimited). */
  walletState: string
  /** The gold margin is before these unpriced currency costs. */
  goldMarginIsConditional: boolean
  economicsFromHypotheticalCraft: boolean
  costs: CurrencyCost[]
  /** Present only while wallet Research Notes were valued by the approved estimate. */
  estimate?: NoteEstimate | null
  /** Consumed currency ids whose cost is NOT in the margin; the only ones a warning may name. */
  unpricedCurrencyIds?: number[]
}

export interface NoteEstimateLine {
  itemId: number
  name: string | null
  count: number
  unitPriceCopper: number | null
  totalCopper: number | null
  iconUrl?: string | null
}

export interface NoteEstimateVariant {
  recipeId: number
  outputName: string | null
  notesPerBatch: number
  batchCostCopper: number | null
  /** Backend-computed ceil(batchCost * 100 / notesPerBatch); null while not completely priced. */
  per100NotesCopper?: number | null
  basis: boolean
  ingredients: NoteEstimateLine[]
}

/** Backend-computed estimate of Notes consumed from the existing wallet; `variants` only in selected detail. */
export interface NoteEstimate {
  perCraftNotes: number
  totalNotes: number
  perCraftCopper: number
  totalCopper: number
  basisRecipeId: number | null
  variants: NoteEstimateVariant[]
}

/** The scope the backend actually calculated with, after it applied its own defaults. */
export interface EffectiveScope {
  kind: string
  discipline: string | null
  characterName: string | null
  rating: number
}

/** The settings the backend actually calculated with, after it applied its own defaults. */
export interface EffectiveSettings {
  useOwnMats: boolean
  allowBuying: boolean
  maxBuyCopper: number
  listingSell: boolean
  listingBuy: boolean
  allowDailyCrafts: boolean
  /** Mystic Forge recipes opted in (default off); absent from older backends, meaning off. */
  allowMysticForge?: boolean
  /** Expert mode (Profit only, default off); absent from older backends, meaning off. */
  expertMode?: boolean
  /**
   * Material Protection as the backend canonicalized it (additive: absent from older backends, in
   * which case the browser must not claim protection was enforced).
   */
  materialProtectionEnabled?: boolean
  /** Canonical protected item IDs the backend calculated with; absent from older backends. */
  protectedItemIds?: number[]
  protectedBankItemIds?: number[]
  protectedMaterialItemIds?: number[]
  /** Finite keep-targets (item id -> units) per store; absent from older backends. */
  protectedBankQuantities?: Record<string, number>
  protectedMaterialQuantities?: Record<string, number>
  /** Canonical manual Bank row intent the backend calculated with; absent from older backends. */
  protectedBankAllocations?: BankAllocation[]
  /** Finite keep-targets per character name (character -> item id -> units); absent from older backends. */
  protectedCharacterQuantities?: Record<string, Record<string, number>>
  protectedCharacterAllocations?: CharacterAllocation[]
}

/**
 * One account source the Crafting Profit calculation requires, as the backend captured it
 * (`web.dto.CalculationFreshnessDto.AccountSourceDto`).
 *
 * `state` is typed as a plain string because a received value is unvalidated transport data: a state
 * this client has no wording for must stay visible rather than read as freshness.
 */
export interface AccountSourceFreshness {
  source: string
  /** Last successful synchronization instant; null only when `state` is `MISSING`. */
  fetchedAt: string | null
  /** `FRESH` | `STALE` | `MISSING`. `STALE` still has usable data behind it. */
  state: string
}

/** Coverage of the feature-relevant tradeable item set by the backend's quote cache. */
export interface PriceCoverage {
  requiredItems: number
  freshItems: number
  staleItems: number
  /** Required items with no stored quote at all; never reported as covered. */
  missingItems: number
  oldestFetchedAt: string | null
  newestFetchedAt: string | null
  /** True only when nothing in the required set is stale or missing. */
  covered: boolean
}

/**
 * Refresh work the backend knows to be unfinished for the inputs it answered from.
 *
 * `taskStatusUrl` is the location the backend advertised for this task; the browser polls that and
 * never rebuilds a task path of its own. A null `taskId` means no task could be admitted.
 */
export interface OutstandingRefresh {
  /** `ACCOUNT` | `TRADING_POST`; the two mechanisms are coordinated separately. */
  kind: string
  /** The account sources this work is expected to refresh; empty for Trading Post work. */
  sources: string[]
  taskId: string | null
  /** The state the task-status route last reported, or `UNKNOWN`/`NONE`. */
  taskState: string | null
  taskStatusUrl: string | null
  /**
   * How this work relates to work already running — including `WAITING_FOR_UNRELATED_TASK`, which
   * means the named task is *not* refreshing these sources.
   */
  reuse: string | null
}

/** Bounded recovery information for refresh work that failed or whose task is no longer known. */
export interface RefreshFailure {
  kind: string
  taskId: string | null
  taskStatusUrl: string | null
  code: string
  message: string
  /** Whether requesting the calculation again can reasonably admit the work again. */
  retryable: boolean
}

/**
 * What a Crafting Profit response says about the inputs its calculation used
 * (`web.dto.CalculationFreshnessDto`).
 *
 * Nothing here is a result. `provisional` describes the *inputs*, not the correctness of the
 * numbers: a provisional result is the ordinary authoritative calculation over the last
 * successfully synchronized inputs. The browser displays these facts, polls what they advertise and
 * asks again — it never infers freshness of its own and never recalculates anything.
 */
export interface CalculationFreshness {
  /** Correlates the response with the request that produced it. */
  requestId: string
  /** Identity of the input generation the calculation used; equal across a row and its detail. */
  calculationId: string
  evaluatedAt: string
  /** True while the inputs are not confirmed current; a succeeded task alone never makes it false. */
  provisional: boolean
  /** False only on the pending response, which carries no rows. */
  resultAvailable: boolean
  accountSources: AccountSourceFreshness[]
  tradingPost: PriceCoverage
  outstandingWork: OutstandingRefresh[]
  failures: RefreshFailure[]
}

/** No usable synchronized inputs existed, so the response carries no rows (HTTP 202). */
export const PROFIT_STATUS_PENDING = 'PENDING'

/**
 * Response body of `POST /api/crafting/profit` (`web.dto.CraftingProfitResponse`).
 *
 * One shape serves both outcomes of the cached-result contract: `rowCount` and `rows` are present
 * for `CALCULATED` and absent for `PENDING`, which is deliberately not an empty result.
 */
export interface CraftingProfitResponse {
  /** `CALCULATED` | `PENDING`; typed as a string because it is unvalidated transport data. */
  status: string
  scope: EffectiveScope
  settings: EffectiveSettings
  /** Null when `PENDING`. */
  rowCount: number | null
  /** Null when `PENDING` — never a fabricated empty list. */
  rows: CraftingRow[] | null
  freshness: CalculationFreshness
}

/** Requested scope. Omitted fields fall back to the backend's documented defaults. */
export interface ScopeRequest {
  kind: string
  discipline?: string
  characterName?: string
  rating?: number
}

/** Request body of `POST /api/crafting/profit`. An empty body requests the documented defaults. */
export interface CraftingProfitRequest {
  scope?: ScopeRequest
  settings?: Partial<EffectiveSettings>
}

/**
 * One requirement in a resolution tree (`web.dto.ResolutionNodeDto`).
 *
 * Resolver fields are authoritative backend facts. The Discovery-only recipeKnowledge field comes
 * from explicit account-known and eligible-discovery sets. The browser displays these fields and
 * nothing else: it does not add the three cost fields up (they already include everything below the
 * node), does not repair or infer a quantity, does not merge two occurrences of the same item and
 * does not read a state out of a price. `recipeId` is the recipe *actually* selected or attempted
 * here — null when no crafting path was selected — and is unrelated to the requested recipe on the
 * envelope, which may differ.
 *
 * The enum-valued fields are typed as plain strings because a received value is transport data this
 * client does not validate; a code it has no wording for must stay visible rather than read as
 * success.
 */
export interface ResolutionNode {
  itemId: number
  /** Null when this operation captured no name; display may fall back to the ID. */
  itemName: string | null
  requestedQuantity: number
  inventoryQuantity: number
  /** Units of this requirement covered by crafting — not the surplus a batch may also produce. */
  craftedQuantity: number
  boughtQuantity: number
  missingQuantity: number
  /** The recipe actually selected or attempted, or null when no crafting path was selected. */
  recipeId: number | null
  craftCount: number
  /** Can exceed `craftedQuantity`, because a recipe produces a whole batch. */
  producedQuantity: number
  characterName: string | null
  /** `craft.AcquisitionMethod` names that actually contributed; several for split sourcing. */
  methods: string[]
  /** `craft.ResolutionState` names that apply; these may coexist with methods. */
  states: string[]
  /** `craft.BlockedReason` names; empty when this requirement is not blocked. */
  blockedReasons: string[]
  /** Inclusive of descendants. Null means no complete value could be established, never zero. */
  cashCostCopper: number | null
  opportunityCostCopper: number | null
  effectiveCostCopper: number | null
  /** Backend display average of effectiveCostCopper per requested item (HALF_UP copper); null if undefined. */
  effectiveUnitCostCopper: number | null
  /** True when the backend rounded effectiveUnitCostCopper. */
  effectiveUnitCostApproximate: boolean
  /** In the resolver's own order; a repeated item stays a separate occurrence. */
  children: ResolutionNode[]
  /**
   * This application's image URL for *this node's own item* - not the requested recipe's output, and
   * not derived from how the requirement was sourced - or null when there is no accepted source.
   */
  iconUrl: string | null
  /** Discovery only: present only for a crafted recipe proven known or eligible to discover. */
  recipeKnowledge?: 'KNOWN' | 'TO_DISCOVER' | null
  /**
   * Exact currency units this node's own craft path consumes (or would, when blocked), as the backend counted them.
   * Currency ids are not item ids. Absent or empty for item-only requirements.
   */
  currencies?: ResolutionCurrency[]
  /** Present only when the selected recipe is a Mystic Forge recipe; quantities above stay the guaranteed minimum. */
  forgeStep?: {
    source: string
    expectedOutputPerCraft: string | null
    minOutput: number | null
    maxOutput: number | null
    /** Executions actually accepted (vendor: whole batches bought). */
    batches: number
    /** Everything the guaranteed-minimum executions physically produced. */
    grossProduced: number
    /** Units a later batch consumed as its own seed: neither sold nor stock. */
    reusedSeed: number
    /** grossProduced - reusedSeed: the only quantity that can become inventory. */
    guaranteedProducedTotal: number
    /** mean x batches - reusedSeed (exact decimal); null unless a verified variable yield. */
    expectedProducedTotal: string | null
    usedQuantity: number
    surplusQuantity: number
  } | null
}

export interface ResolutionCurrency {
  currencyId: number
  name: string
  quantity: number
  /** Units paid from the account wallet's captured balance (owned; value deferred). Absent from older backends. */
  fromWallet?: number
  /** Units reused from surplus an earlier production batch of the same plan credited. */
  fromProduced?: number
  /** Units newly produced for this step by crafted batches (shown as that item's own child requirement). */
  crafted?: number
  /** Units no source could provide. */
  missing?: number
  /** Captured wallet balance before the plan spent anything; null when unknown (never zero or unlimited). */
  walletBalance?: number | null
  /** Same-origin application icon URL of this currency, or null. */
  iconUrl?: string | null
}

/** The effective inputs a resolution response echoes back, in the table response's own shape. */
export interface ResolutionCalculation {
  scope: EffectiveScope
  settings: EffectiveSettings
}

/**
 * Everything a completed fresh-detail response carries *apart from* its echoed calculation.
 *
 * The Profit and Discovery routes share this envelope field for field — identical names, literals and
 * meanings — and differ only in the shape of `calculation`, which is each route's own table request
 * contract (`web.dto.CraftingDiscoveryResolutionResponse`). Presentation that renders the row and the
 * tree therefore takes this type and works for either route, while the association rules of 13.4,
 * which must compare the echoed inputs, stay with the route-specific response type below.
 */
export interface ResolutionDetailView {
  recipeId: number
  /**
   * `FRESH_CALCULATION` or, on the Profit route, `RECALCULATED_FOR_CHANGED_INPUTS`; typed as a
   * string because it is unvalidated transport data.
   */
  consistency: string
  calculatedAt: string
  /**
   * The recipe's row, recalculated in this operation and matching this response's own `tree`. Null
   * only when the route answered `PENDING` — no usable synchronized inputs existed, so nothing was
   * calculated and no row is fabricated.
   */
  row: CraftingRow | null
  /** `AVAILABLE` or `RESULT_UNAVAILABLE`. */
  treeStatus: string
  /** Profit reports the selected result output quantity; Discovery may report one output batch. */
  treeBasis: string
  /** Null only when `treeStatus` is `RESULT_UNAVAILABLE`; never a fabricated empty tree. */
  tree: ResolutionNode | null
}

/**
 * Response body of `POST /api/crafting/profit/resolution`.
 *
 * `recipeId` and `calculation` echo the *requested* identity and inputs, which is what the browser
 * associates the response with; they assert nothing about how the root requirement was sourced.
 * `row` and `tree` are one **fresh** calculation, not a retrieval of the table's earlier result.
 */
export interface SellFromStockItem {
  itemId: number
  name: string | null
  quantity: number
  /** The line total after the 15% TP fee. */
  valueCopper: number
}

export interface SellFromStock {
  items: SellFromStockItem[]
  totalCopper: number
}

export interface CraftingProfitResolutionResponse extends ResolutionDetailView {
  calculation: ResolutionCalculation
  /** Owned materials to sell (Expert mode); absent when none. Its total is already part of the profit. */
  sellFromStock?: SellFromStock | null
  /** `CALCULATED` | `PENDING`, in the Profit table route's own literals. */
  status?: string
  /** The inputs this detail was calculated from, in the table route's shape. */
  freshness?: CalculationFreshness
}

/**
 * The inputs changed since the caller's row, so this response is a complete recalculation and its
 * own `row` — not the caller's older one — is what its `tree` explains.
 */
export const CONSISTENCY_RECALCULATED_FOR_CHANGED_INPUTS = 'RECALCULATED_FOR_CHANGED_INPUTS'

/**
 * Request body of `POST /api/crafting/profit/resolution`.
 *
 * `calculation` is the existing table request contract, so the browser copies the effective scope
 * and settings the table response echoed rather than relying on defaults a second time. Row numbers,
 * prices and material maps are deliberately not part of it.
 *
 * `basedOnCalculationId` is the input generation the displayed table result reported. It lets the
 * backend say whether this detail still explains that generation (`consistency`) instead of leaving
 * the browser to present a newer explanation of an older row.
 */
export interface CraftingProfitResolutionRequest {
  recipeId: number
  calculation: CraftingProfitRequest
  basedOnCalculationId?: string
  /**
   * The selected row's `orderBook.booksVersion`. With it the backend reports `FRESH_CALCULATION` only when the
   * books that row needed are unchanged, so a changed planned count replaces the row instead of being explained
   * beside the older count. Omitted when the row carried none (older backend).
   */
  basedOnOrderBookVersion?: string
}

/* ------------------------------------------------------------------ Crafting Discovery ----------- */

/**
 * Requested Discovery scope (`web.dto.CraftingDiscoveryRequest`).
 *
 * All three members are required and none of them is optional here: Discovery has no All reading and
 * no default scope, and `rating` drives the `recipe.minRating <= rating` filter, so the backend
 * refuses a request that omits it rather than answering with an emptier result. Every value is a fact
 * the selector route supplied — this client neither invents a rating nor offers an All entry.
 */
export interface DiscoveryScopeRequest {
  discipline: string
  characterName: string
  rating: number
}

/**
 * Requested Discovery settings. The one field the route accepts.
 *
 * `allowDailyCrafts` is deliberately absent: the Discovery flow fixes it, and the route maps
 * that contract rather than accepting it as an input.
 */
export interface DiscoverySettingsRequest {
  priceMode: DiscoveryPriceMode
}

/** One price mode for both sides: worst case (instant buy, instant sell) or best case (buy order, listing). */
export type DiscoveryPriceMode = 'INSTANT' | 'LISTING'

/** The Discovery scope the backend actually calculated with. */
export interface EffectiveDiscoveryScope {
  discipline: string
  characterName: string
  rating: number
}

/**
 * The Discovery settings the backend actually calculated with, after it applied its own defaults —
 * which are not Profit's.
 *
 * `allowDailyCrafts` is reported for completeness even though it is not a request field; it is
 * the value Discovery fixed, not one this client chose or may change.
 */
export interface EffectiveDiscoverySettings {
  priceMode: DiscoveryPriceMode
  allowDailyCrafts: boolean
}

/**
 * Request body of `POST /api/crafting/discovery`. Unlike Profit's, the body and its scope are
 * required; omitted settings fields ask the backend for its own documented Discovery defaults.
 *
 * The scope's character is used for both crafting eligibility and owned-material inventory.
 */
export interface CraftingDiscoveryRequest {
  scope: DiscoveryScopeRequest
  settings?: DiscoverySettingsRequest
}

/** Response body of `POST /api/crafting/discovery`. Rows are the same shape as Profit's. */
export interface CraftingDiscoveryResponse {
  scope: EffectiveDiscoveryScope
  settings: EffectiveDiscoverySettings
  rowCount: number
  /** Null on HTTP 202: the account's inputs are missing, so nothing was calculated. */
  rows: CraftingRow[] | null
  /** Recipes the selected character can discover with owned materials, without buying (display filter). */
  ownedRecipeIds?: number[]
  /** `PENDING` (no usable result) or `STALE` (usable result, refresh outstanding). */
  freshness?: { status: string; sources?: string[]; refresh?: string; taskId?: string } | null
}

/** Compact response from the cached static ingredient-dependency search. */
export interface CraftingIngredientSearchResponse {
  recipeIds: number[]
}

/** The effective inputs a Discovery resolution echoes back, in the Discovery table's own shape. */
export interface DiscoveryResolutionCalculation {
  scope: EffectiveDiscoveryScope
  settings: EffectiveDiscoverySettings
}

/**
 * Response body of `POST /api/crafting/discovery/resolution`.
 *
 * The same envelope as the Profit route's, differing only in the echoed `calculation` — Discovery's
 * own one-character scope.
 */
export interface CraftingDiscoveryResolutionResponse extends ResolutionDetailView {
  calculation: DiscoveryResolutionCalculation
}

/**
 * Request body of `POST /api/crafting/discovery/resolution`.
 *
 * `calculation` is the Discovery table request contract, so the browser sends back the effective
 * inputs that table response echoed rather than relying on defaults a second time.
 */
export interface CraftingDiscoveryResolutionRequest {
  recipeId: number
  calculation: CraftingDiscoveryRequest
}

/** The backend error code for a recipe absent from the fresh visible candidate set (13.4). */
export const RECIPE_NOT_IN_CALCULATION = 'RECIPE_NOT_IN_CALCULATION'

/** One synced character discipline offered by `GET /api/crafting/selector-options`. */
export interface CharacterOption {
  characterName: string
  discipline: string
  rating: number
  active: boolean
}

/** Response body of `GET /api/crafting/selector-options`. */
export interface SelectorOptions {
  defaultScopeKind: string
  disciplines: string[]
  characterOptionCount: number
  characterOptions: CharacterOption[]
  /**
   * Set by this client when the backend answered 202: the account's characters were never
   * synchronized. The list is then empty because the data is missing, not because there are none.
   */
  pending?: boolean
}

/**
 * One account bank slot of `GET /api/account/bank` (`docs/ARCHITECTURE.md` section 7).
 *
 * An empty slot is kept in place with `itemId` and `count` both null; that is the backend's
 * empty-slot representation and neither null may be read as item id `0` or an owned count of `0`.
 * `iconUrl` is this application's own image URL for the slot's item
 * (`docs/ARCHITECTURE.md` section 3), or null when there is no item, no retained metadata, or metadata
 * the backend's canonical-source policy rejects. It is served by the backend from its persistent
 * cache; it is never an upstream URL and never a backend filesystem path.
 */
export interface BankSlot {
  slot: number
  itemId: number | null
  count: number | null
  iconUrl: string | null
  rarity: string | null
  /** Cached shared item name; null for an empty slot or missing metadata. */
  itemName?: string | null
  /** False only when the backend can rule out crafting and Mystic Forge use. */
  protectionSelectable?: boolean
  /** Raw cached binding guard of this stack; absent from older backends, null when unbound. */
  binding?: string | null
  /** Raw cached owner guard of this stack; absent from older backends, null when none. */
  boundTo?: string | null
}

/** One observed Bank row of a manually edited item with its reserved units (complete layout guard). */
export interface BankAllocation {
  slot: number
  itemId: number
  reservedUnits: number
  observedCount: number
  binding: string | null
  boundTo: string | null
}

/** One observed character inventory stack of a manually edited item (complete layout guard). */
export interface CharacterAllocation extends BankAllocation {
  character: string
}

/** Response body of `GET /api/account/bank`. `slots` is in the backend's slot order. */
export interface BankContents {
  slotCount: number | null
  slots: BankSlot[] | null
  freshness?: InventoryFreshness
}

/** Backend publication status for a saved account inventory; absent only in legacy fixtures. */
export interface InventoryFreshness {
  status: string
  completedAt: string | null
  refresh: string | null
}

/**
 * One official material-storage position, including unowned positions.
 */
export interface MaterialStack {
  position: number
  itemId: number
  count: number
  iconUrl: string | null
  rarity: string | null
  /** Cached shared item name; null when metadata is missing. */
  itemName?: string | null
}

/** One official material category in game display order. */
export interface MaterialCategory {
  category: number
  name: string
  order: number
  materials: MaterialStack[]
}

/** Response body of `GET /api/account/materials`. `categories` is in the backend's order. */
export interface MaterialStorage {
  categoryCount: number | null
  categories: MaterialCategory[] | null
  freshness?: InventoryFreshness
}

/** Uniform backend error body. */
export interface ApiErrorBody {
  error: string
  message: string
  taskStatusUrl?: string | null
  staleSources?: string[] | null
  retryAfterSeconds?: number | null
}

/**
 * Acceptance body of the three synchronization triggers (`docs/ARCHITECTURE.md` section 6).
 *
 * Returned with HTTP 202 and carrying no outcome of any kind: it says the work was accepted, not
 * that it ran. The outcome is only ever readable from the status resource `statusUrl` names.
 */
export interface SyncTaskAccepted {
  taskId: string
  operation: string
  /** Path of this task's status resource, as advertised by the backend rather than rebuilt here. */
  statusUrl: string
  /** How the request was admitted or joined; informational. */
  admission?: string
  /** False when the referenced task is a narrower earlier run: its success is not this refresh. */
  coversRequest?: boolean
  retryAfterSeconds?: number
}

/** Response body of `GET /api/sync/tasks/{taskId}` (`docs/ARCHITECTURE.md` section 6). */
export interface SyncTaskStatus {
  taskId: string
  operation: string
  /**
   * `PENDING` | `RUNNING` | `SUCCEEDED` | `FAILED`. The sole carrier of the outcome — a known
   * identifier is HTTP 200 whatever its state, so the HTTP status never means the task succeeded.
   * Typed as a string because a received value is transport data this client does not validate.
   */
  state: string
  submittedAt: string
  /** Null while `PENDING`. */
  startedAt: string | null
  /** Null unless the task reached a terminal state. */
  finishedAt: string | null
  /** The backend's sanitized failure code and message; null unless the state is `FAILED`. */
  failure: ApiErrorBody | null
}

/** Request value of `POST /api/prices/refresh`. The backend supports exactly these two variants. */
export type PriceRefreshVariant = 'PROFIT' | 'DISCOVERY'

/** Characters reads (`GET /api/account/characters`). */
export type CharacterReadState =
  | 'AVAILABLE' | 'STALE' | 'PENDING' | 'GRANT_REQUIRED' | 'ENDPOINT_RESTRICTED' | 'NOT_FOUND' | 'UNAVAILABLE'

export interface CharacterDiscipline { discipline: string; rating: number; active: boolean }

export interface CharacterOverview {
  name: string
  profession: string
  race: string
  gender: string
  level: number | null
  createdAt: string | null
  /** Played seconds / defeats / next 365-day birthday, from the backend; null = unknown, never zero. */
  ageSeconds?: number | null
  deaths?: number | null
  nextBirthdayAt?: string | null
  craftingDisciplines: CharacterDiscipline[]
}

export interface CharacterReadResponse {
  state: CharacterReadState
  reason?: string
  message?: string
  freshness?: { completedAt?: string; refresh?: string }
  characterCount?: number
  characters?: CharacterOverview[]
  character?: CharacterOverview
}

export interface EquipmentItemRef {
  itemId: number
  resolved: boolean
  name?: string
  type?: string
  rarity?: string
  icon?: string
  details?: EquipmentItemDetails
}

export interface EquipmentItemDetails {
  description?: string
  level?: number
  subtype?: string
  weightClass?: string
  defense?: number
  minPower?: number
  maxPower?: number
  attributes?: Record<string, number>
  effects?: string[]
  runeBonuses?: string[]
  vendorValue?: number
}

export interface EquipmentAttributeSet {
  available: boolean
  complete: boolean
  values: Record<string, number>
  warnings?: string[]
}
export interface EquipmentStats {
  scope: string
  weaponSets: { A?: EquipmentAttributeSet; B?: EquipmentAttributeSet }
  profiles?: Record<string, { A?: EquipmentAttributeSet; B?: EquipmentAttributeSet }>
}

export interface EquipmentEntry {
  slot?: string
  item: EquipmentItemRef
  location?: string
  upgrades: EquipmentItemRef[]
  infusions: EquipmentItemRef[]
  statId?: number
  statAttributes?: Record<string, number>
  runeCount?: number
  binding?: string
  boundTo?: string
}

export interface EquipmentTab { tab: number; name: string | null; active: boolean; equipment: EquipmentEntry[]; stats?: EquipmentStats }

export interface EquipmentCoverage { generation?: number; completedAt?: string }

export interface CharacterEquipmentTabsResponse {
  state: CharacterReadState
  reason?: string
  message?: string
  character?: string
  parent?: EquipmentCoverage
  equipment?: EquipmentCoverage
  coveredParentGeneration?: number
  tabs?: EquipmentTab[]
  sharedEquipment?: EquipmentEntry[]
}

/** Saved-build tabs read (`GET /api/account/characters/{name}/build-tabs`), mirroring CharacterBuildTabsResponse.java. */
export interface BuildFact { text: string; value?: string; iconUrl?: string }
export interface BuildIdRef { id: number; resolved: boolean; name?: string; iconUrl?: string; description?: string; facts?: BuildFact[] }
export interface BuildSpecRef { id: number; resolved: boolean; name?: string; iconUrl?: string; profession?: string; elite?: boolean; backgroundUrl?: string }
export type BuildTraitPlacement = 'ORDINARY' | 'NONSTANDARD' | 'CONFLICT' | 'UNRESOLVED'
export interface BuildTraitRef {
  id: number; resolved: boolean; name?: string; iconUrl?: string
  specializationId?: number; tier?: number; order?: number; slot?: string; placement: BuildTraitPlacement
  description?: string; facts?: BuildFact[]
}
export interface BuildLegendRef { id: string; resolved: boolean; swapSkill?: BuildIdRef }
export interface BuildSpecialization {
  specialization: BuildSpecRef | null
  /** Selected choices; explicit null entries are unselected positions. */
  traits?: Array<BuildTraitRef | null> | null
  minorTraits?: BuildTraitRef[]
  majorTraits?: BuildTraitRef[]
}
export interface BuildSkills { heal: BuildIdRef | null; utilities: Array<BuildIdRef | null> | null; elite: BuildIdRef | null }
export interface BuildTab {
  tab: number; name?: string; profession?: string; active: boolean
  specializations: BuildSpecialization[]
  skills?: BuildSkills; aquaticSkills?: BuildSkills
  legends?: Array<BuildLegendRef | null>; aquaticLegends?: Array<BuildLegendRef | null>
  pets?: Array<BuildIdRef | null>; aquaticPets?: Array<BuildIdRef | null>
}
export interface CharacterBuildTabsResponse {
  state: CharacterReadState
  reason?: string
  message?: string
  character?: string
  parent?: EquipmentCoverage
  builds?: EquipmentCoverage
  coveredParentGeneration?: number
  tabs?: BuildTab[]
}

/** Character inventory read (`GET /api/account/characters/{name}/inventory`). No rarity/stat fields. */
export interface InventoryItemRef { itemId: number; resolved: boolean; name?: string; icon?: string }

export interface InventorySlot {
  slot: number
  empty: boolean
  item?: InventoryItemRef
  quantity?: number
  binding?: string
  boundTo?: string
  /** Backend Bank eligibility decision; false only when the complete catalog rules the item out. Absent = selectable. */
  protectionSelectable?: boolean
}

export interface InventoryBag {
  bag: number
  installed: boolean
  container?: InventoryItemRef
  capacity?: number
  slots: InventorySlot[]
}

export type InventoryContents = 'HAS_ITEMS' | 'ALL_SLOTS_EMPTY' | 'NO_BAGS'

export interface CharacterInventoryResponse {
  state: CharacterReadState
  reason?: string
  message?: string
  character?: string
  generation?: number
  completedAt?: string
  contents?: InventoryContents
  bags?: InventoryBag[]
}

/* ---- Mystic Forge (web.dto.MysticForgeDtos); backend values only, no frontend domain arithmetic. ---- */
export type ForgeOutcome = 'FIXED' | 'EXPECTED' | 'REFERENCE_RANDOM' | 'UNKNOWN_QUANTITY' | 'RANDOM_ITEM'

export type ForgeDetailLayout = 'COMPACT' | 'COMPACT_WITH_STEP' | 'FULL'

export interface ForgeExpectedAmount { count: number; chance: string | null; rare: boolean; approximate: boolean }

/** How to get an ingredient that the plan crafts with an ordinary recipe. */
export interface ForgeCraftInfo { disciplines: string[]; rating: number | null; state: 'UNLOCKED' | 'DISCOVER' | 'RECIPE_SHEET' | 'UNKNOWN' }

export interface ForgeRecipeRow {
  detailLayout?: ForgeDetailLayout
  recipeId: number
  outputItemId: number
  name: string | null
  iconUrl: string | null
  itemType: string | null
  itemSubtype: string | null
  rarity?: string | null
  weightClass?: string | null
  pathLabel?: string | null
  materialTier?: number | null
  category: 'WEAPONS' | 'ARMOR' | 'MATERIALS' | 'OTHER'
  outcome: ForgeOutcome
  outputCount: number
  expectedMean: string | null
  expectedMax: number | null
  /** Instant sell (= highest bid) per output unit. */
  buyUnitCopper: number | null
  /** Listing sell (= lowest ask) per output unit. */
  sellUnitCopper: number | null
  sourcePage: string | null
  sourceRevision: number | null
  wikiUrl: string | null
  ingredientKinds: number
  /** Names the project's Full material list shows (public recipe data only); absent on older responses. */
  ingredientNames?: string[]
  /** Item ids of the same ingredients, same order; used for the exact numeric search. */
  ingredientIds?: number[]
  /** WIKI (verified mean) or MIDPOINT (estimate of min..max); only for outcome EXPECTED. */
  meanSource?: 'WIKI' | 'MIDPOINT' | 'DISCRETE' | 'TYPICAL' | null
  /** Exact amounts a DISCRETE or TYPICAL recipe can give; absent or null for ranges. */
  expectedAmounts?: ForgeExpectedAmount[] | null
  /** The items a RANDOM_ITEM recipe can make (no prices or chances yet); empty otherwise. */
  possibleOutputs?: ForgeItem[]
  /** The largest count of this item any Forge recipe needs; null or absent when unknown (older backend). */
  largestForgeNeed?: number | null
  /** Names of the category ingredients ("Ascended scepter"): any owned item of that kind counts. */
  categoryIngredients?: string[]
}

/** Public item-menu membership: item ids in a Mystic Forge recipe / in an ordinary crafting recipe. */
export interface MenuItemSets { forgeItemIds: number[]; craftingItemIds: number[] }

export interface ForgeCatalogue {
  status: string
  source: string
  license: string
  recipeCount: number
  referenceCount: number
  recipes: ForgeRecipeRow[]
  /** True while public item metadata is being completed in the background; reread to pick it up. */
  completing?: boolean
}

export interface ForgeItem { itemId: number; name: string | null; iconUrl: string | null; wikiUrl: string | null; rarity?: string | null }

/** Direct ingredients for one batch of the selected recipe. */
export interface ForgeBaseIngredient { item: ForgeItem; quantity: number }

export interface ForgeItemSummary {
  type: string | null
  subtype: string | null
  rarity: string | null
  level: number | null
  minPower: number | null
  maxPower: number | null
  damageType: string | null
  defense: number | null
  weightClass: string | null
  binding: string | null
  prefix: string | null
  complete: boolean
}

export interface ForgeItemSummaryResponse {
  item: ForgeItemSummary | null
  instantBuyCopper: number | null
  instantSellCopper: number | null
  completing: boolean
}

/** Complete reference ingredients for the requested output, independent of the remaining-work plan. */
export interface ForgeRecipePart {
  item: ForgeItem
  quantity: number
  children: ForgeRecipePart[]
  currencies: ForgeRecipeCurrency[]
  copper: number | null
  attempts: number | null
  approximate: boolean
  cutoff: string | null
  acquired: number
  progressPercent: number
  coveredByParent: boolean
  /** How a leaf without a recipe is obtained (wiki capture); display only, empty for other nodes. */
  acquisition: ForgeAcquisition[]
}

/** A named wiki page (achievement category, prerequisite). */
export interface ForgeAcquisitionSource { name: string; link: string; icon: string | null }

/** One way to obtain an ingredient, from the wiki; never changes a quantity, cost or total. */
export interface ForgeAcquisition {
  kind: 'VENDOR' | 'CRAFTING' | 'ACHIEVEMENT' | 'OTHER'
  name: string
  link: string
  icon: string | null
  category: ForgeAcquisitionSource | null
  requirements: { itemId: number | null; name: string; count: number; link: string; icon: string | null }[]
  prerequisite: ForgeAcquisitionSource | null
  cost: { count: number; name: string; link: string; icon: string | null }[]
  disciplines: { name: string; icon: string | null }[]
  level: number | null
  note?: string | null
  discontinued?: boolean
}

export interface ForgeRecipeCurrency {
  currencyId: number
  name: string
  iconUrl: string | null
  wikiUrl: string | null
  needed: number
  acquired: number | null
  progressPercent: number | null
  coveredByParent: boolean
  approximate: boolean
}

export interface ForgeNode {
  craftInfo?: ForgeCraftInfo | null
  item: ForgeItem
  needed: number
  fromOwned: number
  fromSurplus: number
  toCraft: number
  toAcquire: number
  recipeId: number | null
  recipeSource: string | null
  crafts: number
  minRating: number
  disciplines: string | null
  cutoff: string | null
  children: ForgeNode[]
  recipeKnown: boolean | null
  performable: boolean
  assignedCharacter: string | null
  hint: string | null
  /** Units the step actually makes/buys (crafts x output); differs from demand for batch outputs. */
  produced: number
  /** produced beyond this node's own unmet demand, kept for later reuse. */
  newSurplus: number
  /** 1-based position in the backend's dependency-ordered step list; null when the node is not a planned step. */
  step?: number | null
}

export interface ForgeCraftingStep {
  item: ForgeItem
  recipeId: number | null
  recipeSource: string | null
  crafts: number
  produced: number
  toAcquire: number
  newSurplus: number
  disciplines: string | null
  hint: string | null
  recipeKnown: boolean | null
  performable: boolean
  assignedCharacter: string | null
  cutoff: string | null
  root: boolean
  ingredients: { item: ForgeItem; quantity: number }[]
}

export interface ForgeCurrency {
  currencyId: number
  name: string
  iconUrl: string | null
  wikiUrl: string | null
  needed: number
  owned: number | null
  missing: number | null
}

export interface ForgeSeed {
  externalSeedUnits: number
  reusedSeedUnits: number
  grossGuaranteedOutput: number
  netGuaranteedOutput: number
  grossExpectedOutput: string
  netExpectedOutput: string
}

export interface ForgeEconomics {
  outputUnitSellCopper: number | null
  expectedGrossProceedsCopper: number | null
  feeCopper: number | null
  expectedNetProceedsCopper: number | null
  knownShoppingCopper: number
  goldInputCopper: number
  currencyInputs: ForgeCurrency[]
  unpricedInputs: ForgeItem[]
  marginOnShoppingCopper: number | null
  marginCopper: number | null
  conditional: boolean
  fixedOutput: boolean
}

export interface ForgeShoppingLine {
  item: ForgeItem
  needed: number
  fromOwned: number
  toAcquire: number
  unitCopper: number | null
  knownCopper: number | null
  /** `TRADING_POST` (a leaf to buy) or `VENDOR` (a verified vendor purchase batch; currency-only has no gold). */
  source: 'TRADING_POST' | 'VENDOR'
  /** Vendor buys paid for (0 for Trading Post lines). */
  purchases: number
  currencyCosts: { currencyId: number; name: string | null; count: number }[]
  hint: string | null
}

/** A category ingredient line: never priced or bought; owned matching items are consumed first. */
export interface ForgeCategoryLine {
  name: string
  needed: number
  /** The recipe's category count for one batch; `needed` covers all batches. */
  perBatch: number
  wikiUrl: string
  priceCopper: number | null
  owned: number
  consumed: { item: ForgeItem; count: number }[]
  missing: number
}

export interface ForgeProject {
  recipeId: number
  output: ForgeItem | null
  outcome: ForgeOutcome | null
  targetKind: 'OUTPUT_QUANTITY' | 'BATCHES' | null
  requestedTarget: number
  batches: number
  guaranteedOutput: number | null
  complete: boolean
  incompleteReason: string | null
  walletKnown: boolean
  knownGoldCopper: number
  goldCostPartial: boolean
  unpricedItems: ForgeItem[]
  tree: ForgeNode | null
  recipeTree?: ForgeRecipePart | null
  materialProgress?: { percent: number; estimated: boolean; partial: boolean } | null
  baseIngredients?: ForgeBaseIngredient[]
  craftingSteps?: ForgeCraftingStep[]
  meanSource?: 'WIKI' | 'MIDPOINT' | 'DISCRETE' | 'TYPICAL' | null
  /** Exact amounts a DISCRETE or TYPICAL recipe can give; absent or null for ranges. */
  expectedAmounts?: ForgeExpectedAmount[] | null
  /** Wiki page of the recipe. */
  wikiUrl?: string | null
  shopping: ForgeShoppingLine[]
  ownedItems?: { item: ForgeItem; count: number; locations?: string[]; valueCopper?: number | null }[]
  categories?: ForgeCategoryLine[]
  currencies: ForgeCurrency[]
  note: string | null
  seed: ForgeSeed | null
  economics: ForgeEconomics | null
  notes: ForgeNotes | null
  freshness: CalculationFreshness | null
  settings: ForgeSettings
  ownValue: { knownCopper: number; unpricedItems: ForgeItem[] } | null
  clover: { missing: number; attempts: number; percent: number } | null
  rootOwned: number
  comparison: ForgeComparison | null
  /** Wiki acquisition entries of the output item (display only); empty when it has none. */
  outputAcquisition?: ForgeAcquisition[]
}

/** The calculation menu; the backend plans with and echoes exactly these values. */
export interface ForgeSettings {
  priceMode: 'INSTANT_BUY' | 'BUY_ORDER'
  useOwn: boolean
  valueOwn: boolean
  daily: 'CRAFT' | 'BUY'
  promotions: boolean
  reduce: 'NO' | 'YES' | 'TRADABLE' | 'UNTRADABLE'
}

/** The profit sign of one recipe path of a tile: true profit, false loss, null unknown. */
export interface ForgePathMargin { recipeId: number; profitable: boolean | null }
export interface ForgePathMargins { paths: ForgePathMargin[] }

/** Backend comparison; null amounts are unknown, never zero. */
export interface ForgeComparison {
  unitBuyCopper: number | null
  unitSellCopper: number | null
  outputBuyTotalCopper: number | null
  savingsCopper: number | null
  conditional: boolean
  excludesOwnValue: boolean
}

/** Research Notes of the selected how-to; null walletUsed/shortfall = wallet unknown (no production promised). */
export interface ForgeNotes {
  needed: number
  walletKnown: boolean
  walletUsed: number | null
  shortfall: number | null
  containersNeeded: number
  containersCrafted: number
  producedNotes: number
  surplus: number
  producerRecipeId: number | null
  estimateCopper: number | null
  estimateIssue: string | null
  basisRecipeId: number | null
  variants: NoteEstimateVariant[]
  ownedContainers: number
  ownedNotes: number
  acquireContainers: number
  uncoveredNotes: number
  producerLocked: boolean
}
