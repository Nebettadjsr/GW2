import { getJson } from './http'

/** Stored shared rows; figures are null (never zero) when state is UNAVAILABLE. */
export interface DatasetSummary {
  state: 'AVAILABLE' | 'UNAVAILABLE'
  storedRows: number | null
  timestampedRows: number | null
  unknownTimestampRows: number | null
  oldestFetchedAt: string | null
  newestFetchedAt: string | null
}

/** Aggregate counts only; never identities. */
export interface AccountUsageSummary {
  state: 'AVAILABLE' | 'UNAVAILABLE'
  totalAccounts: number | null
  activeLast60Minutes: number | null
  activeNow?: ForegroundActivity | null
}

/** One saved own-account source; counts are null (never zero) unless state is CURRENT or STALE. */
export interface SavedSourceOverview {
  state: 'CURRENT' | 'STALE' | 'NOT_LOADED' | 'UNAVAILABLE'
  count: number | null
  total?: number | null
  completedAt?: string | null
}

/** Members are absent when the connected key does not permit that source. */
export interface AccountOverview {
  characters?: SavedSourceOverview
  recipes?: SavedSourceOverview
  materials?: SavedSourceOverview
}

export type SharedHealth = 'OK' | 'RUNNING' | 'PROBLEM' | 'NOT_RUN'

/**
 * Generic shared-system status: coarse health plus the requesting account's own
 * freshness. Detailed diagnostics are owner-only and arrive from a separate request, so every
 * detailed member is optional and may be absent.
 */
export interface GlobalSystemStatus {
  globalHealth?: SharedHealth
  priceHealth?: SharedHealth
  accountLastRefreshedAt?: string | null
  accountRefreshScope?: string | null
  accountOverview?: AccountOverview | null
  // Owner-only details; never present in the generic response.
  running?: boolean
  lastCheckedAt?: string | null
  lastChangedAt?: string | null
  lastRecipeSyncAt?: string | null
  lastGraphRebuildAt?: string | null
  lastFailure?: string | null
  cachedPriceItems?: number | null
  stalePriceItems?: number | null
  newestPriceFetchedAt?: string | null
  priceCacheError?: string | null
  items?: DatasetSummary | null
  recipes?: DatasetSummary | null
  tradingPostPrices?: DatasetSummary | null
  accounts?: AccountUsageSummary | null
}

type OwnerSummaryKey = 'items' | 'recipes' | 'tradingPostPrices' | 'accounts'

/** Summaries stay optional: an older or partial backend answer renders as "not reported", never zero. */
export type OwnerSystemDetails = Required<Omit<GlobalSystemStatus,
  'globalHealth' | 'priceHealth' | 'accountLastRefreshedAt' | 'accountRefreshScope' | 'accountOverview' | OwnerSummaryKey>>
  & Pick<GlobalSystemStatus, OwnerSummaryKey>

export interface ForegroundActivity {
  state: 'COMPLETE' | 'PARTIAL_STARTUP' | 'TRUNCATED' | 'UNAVAILABLE'
  exactCount: number | null; lowerBound: number | null
}
export type CompatStatus = 'OK' | 'ATTENTION' | 'UNAVAILABLE' | 'MISMATCH'
export interface CompatProbe {
  id: string; label: string; endpoint: string; profile: string; status: CompatStatus; code: string; detail: string
}
export interface CompatVersion { version: string; description: string; reviewed: boolean }
/** Latest in-process public-API compatibility result; owner-only and cache-only (STORY-OPS-008). */
export interface ApiCompatibilityView {
  result: {
    state: 'NOT_CHECKED' | 'RUNNING' | 'COMPLETE'
    checkedAt: string | null
    durationMs: number
    overall: CompatStatus | null
    recipeProfile: string | null
    versions: CompatVersion[]
    newerVersions: string[]
    probes: CompatProbe[]
  }
  stale: boolean
}

export const systemApi = {
  /** Owner-only cached result; never causes an ArenaNet request. */
  readApiCompatibility(): Promise<ApiCompatibilityView> {
    return getJson<ApiCompatibilityView>('/system/api-compatibility')
  },
  readStatus(): Promise<GlobalSystemStatus> {
    return getJson<GlobalSystemStatus>('/system/status')
  },
  /** Owner-only; a non-owner or disconnected caller receives an ordinary 401/403 backend error. */
  readOwnerDetails(): Promise<OwnerSystemDetails> {
    return getJson<OwnerSystemDetails>('/system/status/details')
  }
}
