import { mount } from '@vue/test-utils'
import { defineComponent, h, ref } from 'vue'
import { describe, expect, it, vi } from 'vitest'
import type { ForgeCatalogue, ForgeProject, ForgeRecipeRow } from '@/api/types'

type Flags = {
  catalogueLoading: boolean; catalogueCompleting: boolean; catalogueStalled: boolean; catalogueError: string | null
  projectLoading: boolean; sourceRefreshing: boolean; pending: boolean; stalled: boolean; sourceError: string | null; projectError: string | null
}
const none: Flags = { catalogueLoading: false, catalogueCompleting: false, catalogueStalled: false, catalogueError: null,
  projectLoading: false, sourceRefreshing: false, pending: false, stalled: false, sourceError: null, projectError: null }
const flags = ref<Flags>({ ...none })
const detailOpen = ref(false)
const retry = vi.fn()
const retryCatalogue = vi.fn()

vi.mock('../useMysticForge', async (importOriginal) => {
  const actual = await importOriginal<typeof import('../useMysticForge')>()
  const row = { recipeId: 1, outputItemId: 10, name: 'Thing', category: 'WEAPONS' } as ForgeRecipeRow
  return {
    ...actual,
    useMysticForge: () => ({
      catalogue: { get value() { return { recipes: [row], completing: flags.value.catalogueCompleting } as unknown as ForgeCatalogue } },
      catalogueLoading: { get value() { return flags.value.catalogueLoading } },
      catalogueError: { get value() { return flags.value.catalogueError } },
      catalogueStalled: { get value() { return flags.value.catalogueStalled } },
      projectLoading: { get value() { return flags.value.projectLoading } },
      sourceRefreshing: { get value() { return flags.value.sourceRefreshing } },
      pending: { get value() { return flags.value.pending } },
      stalled: { get value() { return flags.value.stalled } },
      sourceError: { get value() { return flags.value.sourceError } },
      projectError: { get value() { return flags.value.projectError } },
      selectedRecipeId: { get value() { return detailOpen.value ? 1 : null } },
      selectedRow: { get value() { return detailOpen.value ? row : null } },
      currentProject: ref<ForgeProject | null>(null), project: ref(null),
      selectedPaths: ref([]), suffixes: ref(new Map()), tilePaths: () => [], filtered: ref([]), visible: ref([]), hiddenByFilters: ref(0), subtypeOptions: ref([]), rarityOptions: ref([]),
      tab: ref('ALL'), subtype: ref(''), rarity: ref(''), query: ref(''), targetText: ref('1'), settings: ref({}),
      preferencesUnavailable: ref(false), favoriteCount: ref(0), isFavorite: () => false, toggleFavorite: () => {},
      retry, retryCatalogue, activate: vi.fn(), deactivate: vi.fn(), back: vi.fn(), open: vi.fn(), resetToDefaults: vi.fn(),
      setQuery: vi.fn(), setTab: vi.fn(), setSubtype: vi.fn(), setRarity: vi.fn(), setTarget: vi.fn(), setSettings: vi.fn(), showMore: vi.fn(),
      showHiddenByFilters: vi.fn()
    })
  }
})

import MysticForgeScreen from '../MysticForgeScreen.vue'

/** Stands in for ForgeItemSummary: a button per status the real component can emit. */
const SummaryStub = defineComponent({
  emits: ['status'],
  setup(_p, { emit, expose }) {
    expose({ start: vi.fn() })
    return () => h('button', { 'data-test': 'summary-status', onClick: () => emit('status', (globalThis as { __summary?: string }).__summary) })
  }
})

type Header = 'idle' | 'loading' | 'refreshing' | 'failed'
const rows: Array<{ name: string; detail: boolean; set: Partial<Flags>; summary?: 'refreshing' | 'failed'; expected: Header }> = [
  { name: 'list idle', detail: false, set: {}, expected: 'idle' },
  { name: 'list catalogueLoading', detail: false, set: { catalogueLoading: true }, expected: 'loading' },
  { name: 'list catalogue completing', detail: false, set: { catalogueCompleting: true }, expected: 'refreshing' },
  { name: 'list catalogueStalled', detail: false, set: { catalogueCompleting: true, catalogueStalled: true }, expected: 'failed' },
  { name: 'list catalogueError', detail: false, set: { catalogueError: 'down' }, expected: 'failed' },
  { name: 'list failed beats refreshing', detail: false, set: { catalogueError: 'down', catalogueCompleting: true }, expected: 'failed' },
  { name: 'detail idle', detail: true, set: {}, expected: 'idle' },
  { name: 'detail projectLoading', detail: true, set: { projectLoading: true }, expected: 'loading' },
  { name: 'detail catalogueLoading', detail: true, set: { catalogueLoading: true }, expected: 'loading' },
  { name: 'detail sourceRefreshing', detail: true, set: { sourceRefreshing: true }, expected: 'refreshing' },
  { name: 'detail pending / outstanding work rereads', detail: true, set: { pending: true }, expected: 'refreshing' },
  { name: 'detail catalogue completing', detail: true, set: { catalogueCompleting: true }, expected: 'refreshing' },
  { name: 'detail summary rereading', detail: true, set: {}, summary: 'refreshing', expected: 'refreshing' },
  { name: 'detail refreshing beats loading', detail: true, set: { projectLoading: true, sourceRefreshing: true }, expected: 'refreshing' },
  { name: 'detail stalled', detail: true, set: { stalled: true }, expected: 'failed' },
  { name: 'detail stalled while pending', detail: true, set: { stalled: true, pending: true }, expected: 'failed' },
  { name: 'detail sourceError', detail: true, set: { sourceError: 'x' }, expected: 'failed' },
  { name: 'detail projectError', detail: true, set: { projectError: 'x' }, expected: 'failed' },
  { name: 'detail projectError while pending', detail: true, set: { projectError: 'x', pending: true }, expected: 'failed' },
  { name: 'detail catalogueStalled', detail: true, set: { catalogueCompleting: true, catalogueStalled: true }, expected: 'failed' },
  { name: 'detail catalogueError', detail: true, set: { catalogueError: 'down' }, expected: 'failed' },
  { name: 'detail summary failed or stalled', detail: true, set: {}, summary: 'failed', expected: 'failed' }
]
const hooks: Record<Header, string> = { idle: '', loading: 'stale-loading', refreshing: 'stale-data-indicator', failed: 'stale-status-failed' }

describe('Mystic Forge header state: every flag maps in one place', () => {
  it.each(rows)('$name -> $expected', async (r) => {
    flags.value = { ...none, ...r.set }
    detailOpen.value = r.detail
    ;(globalThis as { __summary?: string }).__summary = r.summary ?? 'idle'
    const w = mount(MysticForgeScreen, { global: { stubs: { ForgeItemSummary: SummaryStub, ForgeEquipmentDetail: true, ForgeBrowseFilters: true,
      ForgeRecipePaths: true, DetailsForNerds: true, TradingPostPriceDisclaimer: true } } })
    if (r.summary) await w.find('[data-test="summary-status"]').trigger('click')
    for (const [state, hook] of Object.entries(hooks)) {
      if (hook) expect(w.find(`[data-test="${hook}"]`).exists(), `${state} hook for ${r.name}`).toBe(state === r.expected)
    }
    expect(w.findAll('[data-test="stale-refresh"]')).toHaveLength(1)
    expect(w.text()).not.toMatch(/Retry/)
    w.unmount()
  })

  it.each([['failed', { catalogueStalled: true }], ['failed', { projectError: 'x' }]] as const)('detail Refresh after %j restarts the failed work', async (_s, set) => {
    flags.value = { ...none, ...set }
    detailOpen.value = true
    retry.mockClear(); retryCatalogue.mockClear()
    const w = mount(MysticForgeScreen, { global: { stubs: { ForgeItemSummary: SummaryStub, ForgeEquipmentDetail: true, ForgeBrowseFilters: true,
      ForgeRecipePaths: true, DetailsForNerds: true, TradingPostPriceDisclaimer: true } } })
    await w.find('[data-test="stale-refresh"]').trigger('click')
    expect(retry).toHaveBeenCalledTimes(1)
    expect(retryCatalogue).toHaveBeenCalledTimes('catalogueStalled' in set ? 1 : 0)
    w.unmount()
  })
})
