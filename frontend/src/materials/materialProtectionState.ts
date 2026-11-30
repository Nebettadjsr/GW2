import { effectScope, reactive, watch } from 'vue'
import { connection, registerDeletionCleanup } from '@/api/accountSession'
import type { BankAllocation, CharacterAllocation, EffectiveSettings } from '@/api/types'

/**
 * The one owner of browser-side Material Protection state (STORY-MAT-002).
 *
 * It remembers, per backend-verified account GUID, the committed protected item IDs and the Profit
 * activation preference in browser-local storage, and keeps the autosaved selection for the
 * Bank/Materials UI. It enforces nothing and issues no request: calculation and protection stay in
 * the backend, whose echoed settings are the only source of the "effective" state.
 *
 * Partition key: the verified `accountId` only — never the API key, access context or generation.
 */

export const PREFERENCE_KEY_PREFIX = 'gw2.materialProtection.v1.'
export const PREFERENCE_SCHEMA_VERSION = 1

/** Minimal synchronous key-value port; `localStorage` satisfies it. */
export interface PreferenceStorage {
  getItem(key: string): string | null
  setItem(key: string, value: string): void
  removeItem(key: string): void
}

/** Bounded, secret-free storage diagnostics. */
export type StorageDiagnostic =
  | 'storage-unavailable'
  | 'read-failed'
  | 'write-failed'
  | 'quota-exceeded'
  | 'remove-failed'
  | 'corrupt'
  | 'unsupported-version'

export type RestoreStatus = 'uninitialized' | 'loading' | 'ready'

export type SelectionView = 'bank' | 'materials'
type ViewSelections = Record<SelectionView, number[]>
const emptySelections = (): ViewSelections => ({ bank: [], materials: [] })
const copySelections = (value: ViewSelections): ViewSelections => ({ bank: [...value.bank], materials: [...value.materials] })

/** Finite keep-targets per view: item id -> units to keep (fixed target, not current stock). */
type ViewQuantities = Record<SelectionView, Record<number, number>>
const emptyQuantities = (): ViewQuantities => ({ bank: {}, materials: {} })
const copyQuantities = (value: ViewQuantities): ViewQuantities => ({ bank: { ...value.bank }, materials: { ...value.materials } })

/** Largest supported reservation target (matches the backend's int range). */
export const MAX_RESERVATION_QUANTITY = 2147483647

/** A valid finite target is a nonnegative safe whole number within range; anything else is rejected, never coerced. */
export function validReservationQuantity(value: unknown): value is number {
  return typeof value === 'number' && Number.isSafeInteger(value) && value >= 0 && value <= MAX_RESERVATION_QUANTITY
}

function canonicalQuantityRecord(value: unknown): Record<number, number> {
  const out: Record<number, number> = {}
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return out
  for (const [key, qty] of Object.entries(value as Record<string, unknown>)) {
    const id = Number(key)
    if (Number.isSafeInteger(id) && id > 0 && validReservationQuantity(qty) && qty > 0) out[id] = qty
  }
  return out
}

/** A current Bank row as the last loaded snapshot reports it (positive counts only matter). */
export interface BankRowGuard {
  slot: number
  itemId: number
  count: number
  binding: string | null
  boundTo: string | null
}

/** Manual per-row hints are valid only as a complete guarded group; malformed stored rows are dropped. */
function canonicalAllocations(value: unknown): BankAllocation[] {
  if (!Array.isArray(value)) return []
  const out: BankAllocation[] = []
  const slots = new Set<number>()
  for (const raw of value) {
    if (typeof raw !== 'object' || raw === null) continue
    const r = raw as Record<string, unknown>
    const whole = (v: unknown, min: number): v is number => typeof v === 'number' && Number.isSafeInteger(v) && v >= min && v <= MAX_RESERVATION_QUANTITY
    if (!whole(r.slot, 0) || !whole(r.itemId, 1) || !whole(r.observedCount, 1) || !whole(r.reservedUnits, 0) || r.reservedUnits > r.observedCount) continue
    if (slots.has(r.slot)) continue
    if ((r.binding !== null && typeof r.binding !== 'string') || (r.boundTo !== null && typeof r.boundTo !== 'string')) continue
    slots.add(r.slot)
    out.push({ slot: r.slot, itemId: r.itemId, reservedUnits: r.reservedUnits, observedCount: r.observedCount,
      binding: r.binding ?? null, boundTo: r.boundTo ?? null })
  }
  return out.sort((a, b) => a.slot - b.slot)
}

const copyAllocations = (value: readonly BankAllocation[]): BankAllocation[] => value.map(row => ({ ...row }))

/** Whether a complete hint group describes exactly the current positive-count rows of its item. */
function hintsMatch(rows: readonly BankRowGuard[], hints: readonly BankAllocation[]): boolean {
  if (rows.length === 0 || rows.length !== hints.length) return false
  return rows.every((row, index) => {
    const hint = hints[index]!
    return hint.slot === row.slot && hint.itemId === row.itemId && hint.observedCount === row.count
      && hint.binding === (row.binding ?? null) && hint.boundTo === (row.boundTo ?? null)
  })
}

/** Ascending-slot distribution of a fixed target over rows; the target is never clamped. */
function distribute(rows: readonly BankRowGuard[], target: number): number[] {
  let left = target
  return rows.map(row => {
    const units = Math.min(left, row.count)
    left -= units
    return units
  })
}

/** Finite keep-targets per character name: character -> item id -> units to keep. */
type CharacterQuantities = Record<string, Record<number, number>>
const copyCharacterQuantities = (value: CharacterQuantities): CharacterQuantities =>
  Object.fromEntries(Object.entries(value).map(([name, map]) => [name, { ...map }]))

function canonicalCharacterQuantities(value: unknown): CharacterQuantities {
  const out: CharacterQuantities = {}
  if (typeof value !== 'object' || value === null || Array.isArray(value)) return out
  for (const [name, map] of Object.entries(value as Record<string, unknown>)) {
    const clean = canonicalQuantityRecord(map)
    if (name !== '' && Object.keys(clean).length > 0) out[name] = clean
  }
  return out
}

function canonicalCharacterAllocations(value: unknown): CharacterAllocation[] {
  if (!Array.isArray(value)) return []
  const out: CharacterAllocation[] = []
  const byCharacter = new Map<string, unknown[]>()
  for (const raw of value) {
    const name = (raw as { character?: unknown } | null)?.character
    if (typeof name !== 'string' || name === '') continue
    byCharacter.set(name, [...(byCharacter.get(name) ?? []), raw])
  }
  for (const [character, rows] of byCharacter) for (const row of canonicalAllocations(rows)) out.push({ character, ...row })
  return out
}

const copyCharacterAllocations = (value: readonly CharacterAllocation[]): CharacterAllocation[] => value.map(row => ({ ...row }))

/** Stable comparison form of character keep-targets (ascending character, then item id). */
export function canonicalCharacterQuantityKey(value: unknown): string {
  const canonical = canonicalCharacterQuantities(value)
  return JSON.stringify(Object.keys(canonical).sort().map(name => [name, JSON.parse(canonicalQuantityKey(canonical[name]))]))
}

/** Stable comparison form of character row hints. */
export function canonicalCharacterAllocationKey(value: unknown): string {
  return JSON.stringify(canonicalCharacterAllocations(value).map(r => [r.character, r.slot, r.itemId, r.reservedUnits, r.observedCount, r.binding, r.boundTo])
    .sort((a, b) => String(a[0]).localeCompare(String(b[0])) || (a[1] as number) - (b[1] as number)))
}

interface StoredPreference {
  characterQuantities?: CharacterQuantities
  characterAllocations?: CharacterAllocation[]
  allocations?: BankAllocation[]
  quantities?: ViewQuantities
  version: number
  protectedItemIds: number[]
  enabled: boolean
  /** Optional, backwards compatible. Absent (legacy) means the origin is unknown. */
  sources?: SelectionView[]
  selections?: ViewSelections
}

function canonicalSources(value: unknown): SelectionView[] | null {
  if (!Array.isArray(value)) return null
  const out = new Set<SelectionView>()
  for (const v of value) if (v === 'bank' || v === 'materials') out.add(v)
  return [...out].sort()
}

/** Correlates a calculation request with the account and edit state it was built from. */
export interface RequestToken {
  readonly accountId: string
  readonly editVersion: number
  /** Monotonic request order: only the newest started request may reconcile. */
  readonly sequence: number
}

export interface EffectiveProtection {
  enabled: boolean
  protectedItemIds: number[]
}

/** Unique positive integers in numeric order; everything else is dropped. */
export function canonicalIds(values: unknown): number[] {
  if (!Array.isArray(values)) return []
  const seen = new Set<number>()
  for (const value of values) {
    if (typeof value === 'number' && Number.isSafeInteger(value) && value > 0) seen.add(value)
  }
  return [...seen].sort((a, b) => a - b)
}

/** Stable comparison form of a quantity map: positive whole targets only, ascending by item id. */
export function canonicalQuantityKey(value: unknown): string {
  const entries: [number, number][] = []
  if (typeof value === 'object' && value !== null && !Array.isArray(value)) {
    for (const [key, qty] of Object.entries(value as Record<string, unknown>)) {
      const id = Number(key)
      if (Number.isSafeInteger(id) && id > 0 && validReservationQuantity(qty) && qty > 0) entries.push([id, qty])
    }
  }
  return JSON.stringify(entries.sort((a, b) => a[0] - b[0]))
}

/** Stable comparison form of Bank row hints: ascending by slot, every field significant. */
export function canonicalAllocationKey(value: unknown): string {
  return JSON.stringify(canonicalAllocations(value).map(r => [r.slot, r.itemId, r.reservedUnits, r.observedCount, r.binding, r.boundTo]))
}

function browserStorage(): PreferenceStorage | null {
  try {
    return window.localStorage
  } catch {
    return null
  }
}

export interface MaterialProtectionOptions {
  /** Defaults to `localStorage`; null/undefined-throwing storage degrades to memory. */
  storage?: PreferenceStorage | null
  /** The verified account GUID source; defaults to the connection state. */
  accountId?: () => string | null
}

export function createMaterialProtectionState(options: MaterialProtectionOptions = {}) {
  const storage = options.storage === undefined ? browserStorage() : options.storage
  const currentAccountId = options.accountId ?? (() => connection.accountId)

  const state = reactive({
    accountId: null as string | null,
    status: 'uninitialized' as RestoreStatus,
    committed: [] as number[],
    committedByView: emptySelections(),
    quantitiesByView: emptyQuantities(),
    /** Complete guarded Bank row hints for manually edited items (sum per item equals its fixed target). */
    bankAllocations: [] as BankAllocation[],
    /** Per-character finite keep-targets and complete guarded row hints (Characters inventory). */
    characterQuantities: {} as CharacterQuantities,
    characterAllocations: [] as CharacterAllocation[],
    /** Views the committed selection came from; null when unknown (legacy record). */
    committedSources: null as SelectionView[] | null,
    activation: false,
    diagnostic: null as StorageDiagnostic | null,
    effective: null as EffectiveProtection | null
  })
  /**
   * Latest COMMITTED values per account for this page. It backs restoration when storage is unavailable
   * or a read/write failed, so A->B->A and reconnect never fall back to a stale stored record.
   */
  const shadow = new Map<string, { ids: number[]; enabled: boolean; sources: SelectionView[] | null; selections: ViewSelections; quantities: ViewQuantities; allocations: BankAllocation[];
    characterQuantities: CharacterQuantities; characterAllocations: CharacterAllocation[] }>()
  /**
   * Bumped on every local edit and account change; guards delayed canonical responses. An edit bumps it
   * BEFORE its first reactive mutation, so a synchronous consumer's replacement request already carries
   * the new version and stays reconcilable.
   */
  let editVersion = 0
  /** Last started request; a canonical response is accepted only from this one. */
  let requestSequence = 0
  /** Detached so the watcher outlives whichever component first created the instance. */
  const scope = effectScope(true)

  function restoredSelections(ids: number[], sources: SelectionView[] | null, selections?: ViewSelections): ViewSelections {
    if (selections) return copySelections(selections)
    return { bank: sources?.length === 1 && sources[0] === 'materials' ? [] : [...ids],
      materials: sources?.length === 1 && sources[0] === 'bank' ? [] : [...ids] }
  }

  function syncSelectionTotals(): void {
    state.committed = canonicalIds([...state.committedByView.bank, ...state.committedByView.materials])
  }

  function keyFor(accountId: string): string {
    return PREFERENCE_KEY_PREFIX + accountId
  }

  function diagnose(error: unknown, fallback: StorageDiagnostic): StorageDiagnostic {
    const name = (error as { name?: string } | null)?.name
    return name === 'QuotaExceededError' || name === 'NS_ERROR_DOM_QUOTA_REACHED' ? 'quota-exceeded' : fallback
  }

  function parse(raw: string | null): { value: StoredPreference | null; diagnostic: StorageDiagnostic | null } {
    if (raw === null) return { value: null, diagnostic: null }
    let parsed: unknown
    try {
      parsed = JSON.parse(raw)
    } catch {
      return { value: null, diagnostic: 'corrupt' }
    }
    if (typeof parsed !== 'object' || parsed === null || Array.isArray(parsed)) {
      return { value: null, diagnostic: 'corrupt' }
    }
    const record = parsed as Record<string, unknown>
    if (record.version !== PREFERENCE_SCHEMA_VERSION) return { value: null, diagnostic: 'unsupported-version' }
    return {
      value: {
        version: PREFERENCE_SCHEMA_VERSION,
        protectedItemIds: canonicalIds(record.protectedItemIds),
        enabled: record.enabled === true,
        sources: canonicalSources(record.sources) ?? undefined,
        selections: typeof record.selections === 'object' && record.selections !== null
          ? { bank: canonicalIds((record.selections as ViewSelections).bank), materials: canonicalIds((record.selections as ViewSelections).materials) }
          : undefined,
        quantities: typeof record.quantities === 'object' && record.quantities !== null
          ? { bank: canonicalQuantityRecord((record.quantities as ViewQuantities).bank), materials: canonicalQuantityRecord((record.quantities as ViewQuantities).materials) }
          : undefined,
        allocations: canonicalAllocations(record.allocations),
        characterQuantities: canonicalCharacterQuantities(record.characterQuantities),
        characterAllocations: canonicalCharacterAllocations(record.characterAllocations)
      },
      diagnostic: Array.isArray(record.protectedItemIds) && typeof record.enabled === 'boolean' ? null : 'corrupt'
    }
  }

  /** Writes under the key of the account the caller captured, never "whatever is current". */
  function persist(accountId: string, ids: readonly number[], enabled: boolean, sources: SelectionView[] | null): void {
    if (storage === null) {
      state.diagnostic = 'storage-unavailable'
      return
    }
    const value: StoredPreference = { version: PREFERENCE_SCHEMA_VERSION, protectedItemIds: [...ids], enabled,
      selections: copySelections(state.committedByView), quantities: copyQuantities(state.quantitiesByView),
      allocations: copyAllocations(state.bankAllocations), characterQuantities: copyCharacterQuantities(state.characterQuantities),
      characterAllocations: copyCharacterAllocations(state.characterAllocations) }
    if (sources !== null) value.sources = [...sources]
    try {
      storage.setItem(keyFor(accountId), JSON.stringify(value))
      // A later successful write supersedes earlier write/remove/read/recovered-record diagnostics for this
      // account: the record now stored is the valid committed one. 'storage-unavailable' cannot reach here.
      if (
        state.accountId === accountId &&
        (state.diagnostic === 'write-failed' ||
          state.diagnostic === 'quota-exceeded' ||
          state.diagnostic === 'remove-failed' ||
          state.diagnostic === 'corrupt' ||
          state.diagnostic === 'unsupported-version')
      ) {
        state.diagnostic = null
      } else if (state.accountId === accountId && state.diagnostic === 'read-failed') {
        // A successful write does not prove reads work: clear only after a successful minimal readback.
        try {
          storage.getItem(keyFor(accountId))
          state.diagnostic = null
        } catch {
          // Reads still fail: keep the bounded restoration warning.
        }
      }
    } catch (error) {
      if (state.accountId === accountId) state.diagnostic = diagnose(error, 'write-failed')
    }
  }

  function discardStored(accountId: string): void {
    if (storage === null) return
    try {
      storage.removeItem(keyFor(accountId))
    } catch {
      if (state.accountId === accountId) state.diagnostic = 'remove-failed'
    }
  }

  function reset(): void {
    state.accountId = null
    state.status = 'uninitialized'
    state.committed = []
    state.committedByView = emptySelections()
    state.quantitiesByView = emptyQuantities()
    state.bankAllocations = []
    state.characterQuantities = {}
    state.characterAllocations = []
    state.committedSources = null
    state.activation = false
    state.diagnostic = null
    state.effective = null
  }

  function apply(accountId: string, raw: string | null, readError: unknown, failed: boolean): void {
    state.accountId = accountId
    if (failed) {
      state.diagnostic = diagnose(readError, 'read-failed')
    } else {
      const { value, diagnostic } = parse(raw)
      state.diagnostic = diagnostic
      if (value !== null) {
        state.committed = value.protectedItemIds
        state.activation = value.enabled
        state.committedSources = value.sources ?? null
        state.committedByView = restoredSelections(value.protectedItemIds, value.sources ?? null, value.selections)
        state.quantitiesByView = value.quantities ? copyQuantities(value.quantities) : emptyQuantities()
        state.bankAllocations = value.allocations ? copyAllocations(value.allocations.filter(row => state.quantitiesByView.bank[row.itemId] !== undefined)) : []
        state.characterQuantities = copyCharacterQuantities(value.characterQuantities ?? {})
        state.characterAllocations = copyCharacterAllocations((value.characterAllocations ?? []).filter(row => state.characterQuantities[row.character]?.[row.itemId] !== undefined))
        // A successfully restored committed preference is also this page's latest committed value,
        // but never replaces a newer in-memory commit already in the shadow.
        if (!shadow.has(accountId)) shadow.set(accountId, { ids: [...value.protectedItemIds], enabled: value.enabled,
          sources: value.sources ?? null, selections: copySelections(state.committedByView), quantities: copyQuantities(state.quantitiesByView), allocations: copyAllocations(state.bankAllocations),
          characterQuantities: copyCharacterQuantities(state.characterQuantities), characterAllocations: copyCharacterAllocations(state.characterAllocations) })
      }
      if (diagnostic === 'unsupported-version' || (diagnostic === 'corrupt' && value === null)) {
        discardStored(accountId)
      }
    }
    const latest = shadow.get(accountId)
    if (latest !== undefined) {
      state.committed = [...latest.ids]
      state.activation = latest.enabled
      state.committedSources = latest.sources === null ? null : [...latest.sources]
      state.committedByView = copySelections(latest.selections)
      state.quantitiesByView = copyQuantities(latest.quantities)
      state.bankAllocations = copyAllocations(latest.allocations)
      state.characterQuantities = copyCharacterQuantities(latest.characterQuantities)
      state.characterAllocations = copyCharacterAllocations(latest.characterAllocations)
    }
    syncSelectionTotals()
    state.status = 'ready'
  }

  function accountChanged(accountId: string | null): void {
    editVersion += 1
    reset()
    if (accountId === null) return
    if (storage === null) {
      apply(accountId, null, null, false)
      state.diagnostic = 'storage-unavailable'
      return
    }
    let read: string | null
    try {
      read = storage.getItem(keyFor(accountId))
    } catch (error) {
      apply(accountId, null, error, true)
      return
    }
    apply(accountId, read, null, false)
  }

  scope.run(() => watch(currentAccountId, accountChanged, { flush: 'sync', immediate: true }))
  const stop = (): void => {
    scope.stop()
    editVersion += 1
    reset()
  }

  function ready(): string | null {
    return state.status === 'ready' && state.accountId !== null ? state.accountId : null
  }

  /** One checkbox/tile click: toggles the item in this view's selection and autosaves once. */
  function togglePending(itemId: number, view: SelectionView): void {
    if (ready() === null) return
    editVersion += 1
    const next = new Set(state.committedByView[view])
    if (next.has(itemId)) next.delete(itemId)
    else next.add(itemId)
    dropFiniteFor(view, [itemId])
    state.committedByView[view] = canonicalIds([...next])
    save()
  }

  /** A partially selected group becomes fully selected; a full group is deselected. */
  function togglePendingGroup(itemIds: readonly number[], view: SelectionView): void {
    const ids = canonicalIds(itemIds)
    if (ready() === null || ids.length === 0) return
    editVersion += 1
    const next = new Set(state.committedByView[view])
    const deselect = ids.every(id => next.has(id))
    for (const id of ids) {
      if (deselect) next.delete(id)
      else next.add(id)
    }
    dropFiniteFor(view, ids)
    state.committedByView[view] = canonicalIds([...next])
    save()
  }

  /**
   * Every edit is autosaved: the in-memory selection is the committed one, the shadow carries it even
   * when the storage write fails, and exactly one preference write follows.
   */
  function save(): void {
    const accountId = ready()
    if (accountId === null) return
    syncSelectionTotals()
    state.committedSources = (['bank', 'materials'] as const).filter(source => state.committedByView[source].length > 0 || Object.keys(state.quantitiesByView[source]).length > 0)
    // Empty-selection safety rule: an empty selection cannot stay activated, and a later
    // non-empty one must not silently re-enable it.
    const hasFinite = Object.keys(state.quantitiesByView.bank).length + Object.keys(state.quantitiesByView.materials).length > 0
      || Object.keys(state.characterQuantities).length > 0
    if (state.committed.length === 0 && !hasFinite) state.activation = false
    shadow.set(accountId, { ids: [...state.committed], enabled: state.activation,
      sources: state.committedSources && [...state.committedSources], selections: copySelections(state.committedByView),
      quantities: copyQuantities(state.quantitiesByView), allocations: copyAllocations(state.bankAllocations),
      characterQuantities: copyCharacterQuantities(state.characterQuantities), characterAllocations: copyCharacterAllocations(state.characterAllocations) })
    persist(accountId, state.committed, state.activation, state.committedSources)
  }

  /** ALL wins over a finite target for the same item; clearing ALL leaves no stale finite target. */
  function dropFiniteFor(view: SelectionView, ids: Iterable<number>): void {
    for (const id of ids) delete state.quantitiesByView[view][id]
    if (view === 'bank') {
      const gone = new Set(ids)
      state.bankAllocations = state.bankAllocations.filter(row => !gone.has(row.itemId))
    }
  }

  /**
   * Sets a finite keep-target for one item in one view. Zero clears. Invalid input is rejected (returns
   * false) and the existing preference is left untouched.
   */
  function reserveQuantity(itemId: number, view: SelectionView, quantity: unknown): boolean {
    if (ready() === null || !Number.isSafeInteger(itemId) || itemId <= 0 || !validReservationQuantity(quantity)) return false
    editVersion += 1
    state.committedByView[view] = state.committedByView[view].filter(id => id !== itemId)
    if (view === 'bank') state.bankAllocations = state.bankAllocations.filter(row => row.itemId !== itemId)
    if (quantity === 0) delete state.quantitiesByView[view][itemId]
    else state.quantitiesByView[view][itemId] = quantity
    save()
    return true
  }

  /** Hint rows of one item, ascending by slot. */
  function hintsOf(itemId: number): BankAllocation[] {
    return state.bankAllocations.filter(row => row.itemId === itemId)
  }

  /**
   * Units reserved per current positive-count stack of one item, ascending by slot. Legacy ALL reserves
   * every stack; a matching complete hint group is kept; any layout difference redistributes the fixed
   * target ascending. An item with no reservation reserves nothing.
   */
  function bankUnits(itemId: number, rows: readonly BankRowGuard[]): Map<number, number> {
    const current = rows.filter(row => row.itemId === itemId && row.count > 0).sort((a, b) => a.slot - b.slot)
    const out = new Map<number, number>()
    if (state.committedByView.bank.includes(itemId)) {
      for (const row of current) out.set(row.slot, row.count)
      return out
    }
    const target = state.quantitiesByView.bank[itemId] ?? 0
    if (target <= 0) return out
    const hints = hintsOf(itemId)
    const units = hints.length > 0 && hintsMatch(current, hints) ? hints.map(h => h.reservedUnits) : distribute(current, target)
    current.forEach((row, index) => out.set(row.slot, units[index]!))
    return out
  }

  /**
   * One Bank stack click: only that stack toggles (full -> zero; partial/zero -> full current count), the
   * other stacks keep their current allocation, the new sum is the fixed target and the complete guarded
   * rows are the hints. One autosave.
   */
  function toggleBankStack(itemId: number, slot: number, rows: readonly BankRowGuard[]): void {
    if (ready() === null) return
    const current = rows.filter(row => row.itemId === itemId && row.count > 0).sort((a, b) => a.slot - b.slot)
    const target = current.find(row => row.slot === slot)
    if (target === undefined) return
    const units = bankUnits(itemId, current)
    units.set(slot, units.get(slot) === target.count ? 0 : target.count)
    const sum = [...units.values()].reduce((a, b) => a + b, 0)
    if (sum > MAX_RESERVATION_QUANTITY) return // reject before touching any valid existing intent
    editVersion += 1
    state.committedByView.bank = state.committedByView.bank.filter(id => id !== itemId)
    state.bankAllocations = state.bankAllocations.filter(row => row.itemId !== itemId)
    if (sum <= 0) {
      delete state.quantitiesByView.bank[itemId]
    } else {
      state.quantitiesByView.bank[itemId] = sum
      state.bankAllocations = [...state.bankAllocations, ...current.map(row => ({ slot: row.slot, itemId, reservedUnits: units.get(row.slot) ?? 0,
        observedCount: row.count, binding: row.binding ?? null, boundTo: row.boundTo ?? null }))].sort((a, b) => a.slot - b.slot)
    }
    save()
  }

  /**
   * Drops manual hints whose complete guarded layout no longer matches the loaded snapshot; the fixed
   * target stays and redistributes. At most one preference write per call, none when nothing is stale.
   */
  function pruneStaleBankHints(rows: readonly BankRowGuard[]): void {
    if (ready() === null || rows.length === 0 || state.bankAllocations.length === 0) return
    const stale = new Set<number>()
    for (const itemId of new Set(state.bankAllocations.map(row => row.itemId))) {
      const current = rows.filter(row => row.itemId === itemId && row.count > 0).sort((a, b) => a.slot - b.slot)
      if (!hintsMatch(current, hintsOf(itemId))) stale.add(itemId)
    }
    if (stale.size === 0) return
    editVersion += 1
    state.bankAllocations = state.bankAllocations.filter(row => !stale.has(row.itemId))
    save()
  }

  /** Complete hint groups to send, only for items still carrying a finite bank target. */
  function allocationsFor(): BankAllocation[] {
    return copyAllocations(state.bankAllocations.filter(row => (state.quantitiesByView.bank[row.itemId] ?? 0) > 0
      && !state.committedByView.bank.includes(row.itemId)))
  }

  /** Hint rows of one character's item, ascending by slot, in the shared Bank shape. */
  function characterHintsOf(character: string, itemId: number): BankAllocation[] {
    return state.characterAllocations.filter(row => row.character === character && row.itemId === itemId).map(row => ({
      slot: row.slot, itemId: row.itemId, reservedUnits: row.reservedUnits, observedCount: row.observedCount, binding: row.binding, boundTo: row.boundTo }))
  }

  function setCharacterTarget(character: string, itemId: number, target: number, hints: BankAllocation[]): void {
    state.characterAllocations = state.characterAllocations.filter(row => !(row.character === character && row.itemId === itemId))
    const map = { ...(state.characterQuantities[character] ?? {}) }
    if (target <= 0) delete map[itemId]
    else {
      map[itemId] = target
      state.characterAllocations = [...state.characterAllocations, ...hints.map(h => ({ character, ...h }))]
    }
    if (Object.keys(map).length === 0) delete state.characterQuantities[character]
    else state.characterQuantities[character] = map
  }

  /** Reserved units per current stack of one item of one character (matching hints, or ascending redistribution). */
  function characterUnits(character: string, itemId: number, rows: readonly BankRowGuard[]): Map<number, number> {
    const current = rows.filter(row => row.itemId === itemId && row.count > 0).sort((a, b) => a.slot - b.slot)
    const out = new Map<number, number>()
    const target = state.characterQuantities[character]?.[itemId] ?? 0
    if (target <= 0) return out
    const hints = characterHintsOf(character, itemId)
    const units = hints.length > 0 && hintsMatch(current, hints) ? hints.map(h => h.reservedUnits) : distribute(current, target)
    current.forEach((row, index) => out.set(row.slot, units[index]!))
    return out
  }

  /** One character stack click: only that stack toggles (full -> zero; partial/zero -> full), one autosave. */
  function toggleCharacterStack(character: string, itemId: number, slot: number, rows: readonly BankRowGuard[]): void {
    if (ready() === null || character === '') return
    const current = rows.filter(row => row.itemId === itemId && row.count > 0).sort((a, b) => a.slot - b.slot)
    const target = current.find(row => row.slot === slot)
    if (target === undefined) return
    const units = characterUnits(character, itemId, current)
    units.set(slot, units.get(slot) === target.count ? 0 : target.count)
    const sum = [...units.values()].reduce((a, b) => a + b, 0)
    if (sum > MAX_RESERVATION_QUANTITY) return
    editVersion += 1
    setCharacterTarget(character, itemId, sum, current.map(row => ({ slot: row.slot, itemId, reservedUnits: units.get(row.slot) ?? 0,
      observedCount: row.count, binding: row.binding ?? null, boundTo: row.boundTo ?? null })))
    save()
  }

  /** Numeric entry: the fixed target of one character's item (zero clears); it never touches another character, Bank or Materials. */
  function reserveCharacterQuantity(character: string, itemId: number, quantity: unknown): boolean {
    if (ready() === null || character === '' || !Number.isSafeInteger(itemId) || itemId <= 0 || !validReservationQuantity(quantity)) return false
    editVersion += 1
    setCharacterTarget(character, itemId, quantity, [])
    save()
    return true
  }

  /** Drops one character's hints whose guarded layout no longer matches its loaded snapshot. */
  function pruneStaleCharacterHints(character: string, rows: readonly BankRowGuard[]): void {
    if (ready() === null || rows.length === 0) return
    const stale = new Set<number>()
    for (const itemId of new Set(state.characterAllocations.filter(row => row.character === character).map(row => row.itemId))) {
      const current = rows.filter(row => row.itemId === itemId && row.count > 0).sort((a, b) => a.slot - b.slot)
      if (!hintsMatch(current, characterHintsOf(character, itemId))) stale.add(itemId)
    }
    if (stale.size === 0) return
    editVersion += 1
    state.characterAllocations = state.characterAllocations.filter(row => !(row.character === character && stale.has(row.itemId)))
    save()
  }

  /** The finite keep-target of an item in a view, or 0 when it has none. */
  function quantityFor(view: SelectionView, itemId: number): number {
    return state.quantitiesByView[view][itemId] ?? 0
  }

  /** The stored Profit activation preference. */
  function setActivation(enabled: boolean): void {
    const accountId = ready()
    if (accountId === null) return
    editVersion += 1
    state.activation = enabled
    shadow.set(accountId, { ids: [...state.committed], enabled, sources: state.committedSources && [...state.committedSources],
      selections: copySelections(state.committedByView), quantities: copyQuantities(state.quantitiesByView),
      allocations: copyAllocations(state.bankAllocations), characterQuantities: copyCharacterQuantities(state.characterQuantities),
      characterAllocations: copyCharacterAllocations(state.characterAllocations) })
    persist(accountId, state.committed, enabled, state.committedSources)
  }

  /**
   * Account-data deletion: removes only this GUID's persisted record and in-memory shadow, and clears the
   * reactive state when that account is the current one. Other GUIDs' preferences are untouched.
   */
  function forgetAccount(accountId: string): void {
    shadow.delete(accountId)
    if (storage !== null) {
      try {
        storage.removeItem(keyFor(accountId))
      } catch {
        /* nothing more can be done; the record is only a preference cache */
      }
    }
    if (state.accountId === accountId) {
      editVersion += 1
      reset()
      // A late deletion can belong to an older intent while a newer explicit connection is retained.
      // Keep its controls usable with empty preferences, without re-reading the deleted record.
      if (currentAccountId() === accountId) apply(accountId, null, null, false)
    }
  }

  /** Captures the account and edit state a later request is built from; null before restoration. */
  function beginRequest(): RequestToken | null {
    const accountId = ready()
    if (accountId === null) return null
    requestSequence += 1
    return { accountId, editVersion, sequence: requestSequence }
  }

  /**
   * Applies the backend's echoed settings to the effective state, only if the account and edit state
   * are still those the request was built from and it is the newest started request. A current response
   * with omitted fields clears the effective claim; a stale one changes nothing.
   * The committed browser preference is never overwritten.
   */
  function reconcile(token: RequestToken | null, settings: Partial<EffectiveSettings> | null | undefined): boolean {
    if (token === null) return false
    if (
      token.accountId !== state.accountId ||
      token.editVersion !== editVersion ||
      token.sequence !== requestSequence ||
      ready() === null
    ) {
      return false
    }
    if (settings == null || typeof settings.materialProtectionEnabled !== 'boolean' || !Array.isArray(settings.protectedItemIds)) {
      // The newest response makes no protection claim: drop any earlier effective claim only.
      state.effective = null
      return false
    }
    state.effective = {
      enabled: settings.materialProtectionEnabled,
      protectedItemIds: canonicalIds(settings.protectedItemIds)
    }
    return true
  }

  return {
    state,
    committedFor: (view: SelectionView) => state.committedByView[view],
    reserveQuantity,
    quantityFor,
    bankUnits,
    toggleBankStack,
    pruneStaleBankHints,
    allocationsFor,
    characterUnits,
    toggleCharacterStack,
    reserveCharacterQuantity,
    pruneStaleCharacterHints,
    characterQuantityFor: (character: string, itemId: number) => state.characterQuantities[character]?.[itemId] ?? 0,
    characterQuantitiesFor: () => copyCharacterQuantities(state.characterQuantities),
    characterAllocationsFor: () => copyCharacterAllocations(state.characterAllocations.filter(row => (state.characterQuantities[row.character]?.[row.itemId] ?? 0) > 0)),
    quantitiesFor: (view: SelectionView) => ({ ...state.quantitiesByView[view] }),
    togglePending,
    togglePendingGroup,
    setActivation,
    beginRequest,
    reconcile,
    forgetAccount,
    dispose: stop
  }
}

export type MaterialProtectionState = ReturnType<typeof createMaterialProtectionState>

let shared: MaterialProtectionState | null = null

/** The application-wide instance every Material Protection consumer must share. */
export function useMaterialProtection(): MaterialProtectionState {
  shared ??= createMaterialProtectionState()
  return shared
}

/** Test support. */
export function resetMaterialProtection(): void {
  shared?.dispose()
  shared = null
}

// Account-data deletion removes this GUID's preference record and shadow (STORY-DELETE-002).
registerDeletionCleanup(accountId => useMaterialProtection().forgetAccount(accountId))
