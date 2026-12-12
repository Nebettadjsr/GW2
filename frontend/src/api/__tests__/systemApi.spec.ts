import { afterEach, describe, expect, it, vi } from 'vitest'
import { ACCOUNT_CHANGED_CODE, ApiRequestError, installAccountTransport, type AccountTransport } from '../http'
import { systemApi } from '../systemApi'

function stubFetch(status: number, body: unknown): ReturnType<typeof vi.fn> {
  const stub = vi.fn(() => Promise.resolve(new Response(JSON.stringify(body), {
    status, headers: { 'Content-Type': 'application/json' }
  })))
  vi.stubGlobal('fetch', stub)
  return stub
}

afterEach(() => { vi.unstubAllGlobals(); installAccountTransport(null) })

describe('systemApi', () => {
  it('readsTheGenericStatusWithoutAnyDetailedField', async () => {
    const stub = stubFetch(200, { globalHealth: 'OK', priceHealth: 'NOT_RUN' })
    const status = await systemApi.readStatus()
    expect(stub.mock.calls[0]?.[0]).toBe('/api/system/status')
    expect(status.globalHealth).toBe('OK')
    expect(status.lastFailure).toBeUndefined()
  })

  it('readsOwnerDetailsFromADistinctRouteAndSurfacesDenialAsAnError', async () => {
    const stub = stubFetch(403, { error: 'OWNER_REQUIRED', message: 'restricted' })
    await expect(systemApi.readOwnerDetails()).rejects.toBeInstanceOf(ApiRequestError)
    expect(stub.mock.calls[0]?.[0]).toBe('/api/system/status/details')
  })

  const transport = (over: Partial<AccountTransport> = {}): AccountTransport => ({
    begin: async () => ({ generation: 1, headers: { 'X-T': '1' } }), isCurrent: () => true,
    recover: async () => true, ...over
  })

  it('sendsTheApiCompatibilityReadThroughTheAccountTransportWithLeaseHeaders', async () => {
    const stub = vi.fn(() => Promise.resolve(new Response(JSON.stringify({ state: 'NOT_CHECKED' }), {
      status: 200, headers: { 'Content-Type': 'application/json' }
    })))
    vi.stubGlobal('fetch', stub)
    const begin = vi.fn(async (sendKey: boolean) => ({ generation: 7, headers: { 'X-Account-Context': 'ctx-a' }, sendKey }))
    const isCurrent = vi.fn(() => true)
    installAccountTransport(transport({ begin: begin as AccountTransport['begin'], isCurrent }))
    await systemApi.readApiCompatibility()
    const calls = stub.mock.calls as unknown as Array<[string, RequestInit]>
    expect(calls.map((c) => [c[0], c[1].method])).toEqual([
      ['/api/system/api-compatibility', 'GET']])
    for (const c of calls) {
      const h = c[1].headers as Record<string, string>
      expect(h['X-Account-Context']).toBe('ctx-a')
      expect(h['X-GW2-API-Key']).toBeUndefined()
    }
    expect(begin.mock.calls).toEqual([[false]])
    expect(isCurrent).toHaveBeenCalled()
  })

  it('rejectsACompatibilityAnswerArrivingAfterTheAccountChanged', async () => {
    stubFetch(200, { state: 'NOT_CHECKED' })
    installAccountTransport(transport({ isCurrent: () => false }))
    await expect(systemApi.readApiCompatibility()).rejects.toMatchObject({ code: ACCOUNT_CHANGED_CODE })
  })
})
