import { afterEach, describe, expect, it, vi } from 'vitest'
import { installAccountTransport } from '../http'
import { mysticForgeApi } from '../mysticForgeApi'

/** The path-margins route is account-scoped like the project route: it must carry the account context. */
afterEach(() => { installAccountTransport(null); vi.unstubAllGlobals() })

describe('Forge path-margins transport', () => {
  it.each([['loadProject'], ['loadPathMargins']] as const)('sends X-Account-Context for %s', async (method) => {
    const begin = vi.fn(async () => ({ generation: 1, headers: { 'X-Account-Context': 'ctx' } }))
    installAccountTransport({ begin, isCurrent: () => true, recover: async () => false })
    const fetchStub = vi.fn(async () => new Response(JSON.stringify({ paths: [] }), {
      status: 200, headers: { 'Content-Type': 'application/json' }
    }))
    vi.stubGlobal('fetch', fetchStub)

    const call = mysticForgeApi[method]
    await call!(7, 2, { priceMode: 'SELL' } as never)

    const [path, init] = fetchStub.mock.calls[0] as unknown as [string, RequestInit]
    expect(path).toBe(method === 'loadProject' ? '/api/mystic-forge/project' : '/api/mystic-forge/path-margins')
    expect((init.headers as Record<string, string>)['X-Account-Context']).toBe('ctx')
  })
})
