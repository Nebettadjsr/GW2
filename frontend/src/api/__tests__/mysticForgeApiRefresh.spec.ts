import { afterEach, describe, expect, it, vi } from 'vitest'

const getJson = vi.fn<(path: string) => Promise<unknown>>().mockResolvedValue({ recipes: [] })
vi.mock('@/api/http', async (importOriginal) => ({ ...(await importOriginal<object>()), getJson: (p: string) => getJson(p) }))
const startProfitDataRefresh = vi.fn(async () => ({ taskId: 'a' }))
const readTaskStatus = vi.fn<(url: string) => Promise<unknown>>().mockResolvedValue({ state: 'RUNNING' })
vi.mock('@/api/syncApi', () => ({ syncApi: { startProfitDataRefresh: () => startProfitDataRefresh(), readTaskStatus: (u: string) => readTaskStatus(u) } }))

afterEach(() => vi.clearAllMocks())

describe('mysticForgeApi catalogue and source refresh', () => {
  it('reads the catalogue from the recipes route', async () => {
    const { mysticForgeApi } = await import('@/api/mysticForgeApi')
    await expect(mysticForgeApi.loadCatalogue()).resolves.toEqual({ recipes: [] })
    expect(getJson).toHaveBeenCalledWith('/mystic-forge/recipes')
  })

  it('starts the existing account-data refresh and reads the given task status URL', async () => {
    const { mysticForgeApi } = await import('@/api/mysticForgeApi')
    await expect(mysticForgeApi.startSourceRefresh?.()).resolves.toEqual({ taskId: 'a' })
    await mysticForgeApi.readSourceTask?.('/sync/tasks/9')
    expect(readTaskStatus).toHaveBeenCalledWith('/sync/tasks/9')
  })
})
