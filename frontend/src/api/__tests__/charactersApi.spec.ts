import { afterEach, describe, expect, it, vi } from 'vitest'

const getStateJson = vi.fn<(path: string) => Promise<unknown>>().mockResolvedValue({ state: 'AVAILABLE' })
const postJson = vi.fn<(path: string, body: unknown) => Promise<unknown>>().mockResolvedValue({ taskId: 't' })
vi.mock('@/api/http', async (importOriginal) => ({
  ...(await importOriginal<object>()),
  getStateJson: (p: string) => getStateJson(p),
  postJson: (p: string, b: unknown) => postJson(p, b)
}))

afterEach(() => { getStateJson.mockClear(); postJson.mockClear() })

describe('charactersApi requests', () => {
  it('reads the roster from the account characters route', async () => {
    const { charactersApi } = await import('@/api/charactersApi')
    await expect(charactersApi.loadRoster()).resolves.toEqual({ state: 'AVAILABLE' })
    expect(getStateJson).toHaveBeenCalledWith('/account/characters')
  })

  it('path-encodes a character name with spaces and slashes on every per-character read', async () => {
    const { charactersApi } = await import('@/api/charactersApi')
    const name = 'Mäl/Ørn Fire'
    const enc = encodeURIComponent(name)
    await charactersApi.loadCharacter(name)
    await charactersApi.loadEquipmentTabs(name)
    await charactersApi.loadInventory(name)
    await charactersApi.loadBuildTabs(name)
    expect(getStateJson.mock.calls.map((c) => c[0])).toEqual([
      `/account/characters/${enc}`,
      `/account/characters/${enc}/equipment-tabs`,
      `/account/characters/${enc}/inventory`,
      `/account/characters/${enc}/build-tabs`
    ])
    expect(enc).not.toContain('/')
  })

  it('triggers the build-tab and equipment-tab refreshes with an empty body', async () => {
    const { charactersApi } = await import('@/api/charactersApi')
    await charactersApi.startBuildTabsRefresh()
    await charactersApi.startEquipmentTabsRefresh()
    expect(postJson.mock.calls).toEqual([
      ['/sync/account/character-build-tabs', {}],
      ['/sync/account/character-equipment-tabs', {}]
    ])
  })

  it('lets a rejected request reach the caller', async () => {
    getStateJson.mockRejectedValueOnce(new Error('network'))
    const { charactersApi } = await import('@/api/charactersApi')
    await expect(charactersApi.loadRoster()).rejects.toThrow('network')
  })
})
