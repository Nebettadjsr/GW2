import { afterEach, describe, expect, it, vi } from 'vitest'
import { ApiRequestError, installAccountTransport } from '@/api/http'
import { feedbackApi, ownerFeedbackApi } from '../feedbackApi'

/** The feedback routes use the account transport: the context header, the 429 field and no direct fetch in components. */
function installTransport(): void {
  installAccountTransport({
    begin: async () => ({ generation: 1, headers: { 'X-Account-Context': 'ctx-1' } }),
    isCurrent: () => true,
    recover: async () => false
  })
}

afterEach(() => {
  installAccountTransport(null)
  vi.unstubAllGlobals()
})

describe('feedback requests', () => {
  it('carry X-Account-Context on reads, image downloads, uploads and deletes', async () => {
    installTransport()
    const calls: { path: string; init: RequestInit }[] = []
    vi.stubGlobal('fetch', vi.fn(async (path: string, init: RequestInit) => {
      calls.push({ path, init })
      if (init.method === 'DELETE') return new Response(null, { status: 204 })
      if (path.includes('/images/')) return new Response(new Uint8Array([1]), { headers: { 'Content-Type': 'image/png' } })
      return new Response('{"count":0,"id":"i"}', { headers: { 'Content-Type': 'application/json' } })
    }))

    await feedbackApi.unread()
    await feedbackApi.image('img-1')
    await feedbackApi.attach('t1', 'm1', new File(['x'], 'a.png', { type: 'image/png' }))
    await feedbackApi.remove('t1')

    expect(calls.map((call) => call.path)).toEqual([
      '/api/account/feedback/unread', '/api/account/feedback/images/img-1',
      '/api/account/feedback/tickets/t1/messages/m1/images', '/api/account/feedback/tickets/t1'
    ])
    for (const call of calls) {
      expect((call.init.headers as Record<string, string>)['X-Account-Context']).toBe('ctx-1')
    }
    const upload = calls[2]!.init
    expect(upload.body).toBeInstanceOf(FormData)
    expect((upload.body as FormData).get('image')).toBeInstanceOf(File)
    expect(Object.keys(upload.headers as object).map((name) => name.toLowerCase())).not.toContain('content-type')
  })

  it('fill retryAfterSeconds on the error of a 429', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response(
      JSON.stringify({ error: 'FEEDBACK_RATE_LIMITED', message: 'Slow down', retryAfterSeconds: 30 }),
      { status: 429, headers: { 'Content-Type': 'application/json' } })))
    const error = await feedbackApi.reply('t', 'hi').catch((cause: unknown) => cause)
    expect(error).toBeInstanceOf(ApiRequestError)
    expect((error as ApiRequestError).retryAfterSeconds).toBe(30)
  })
})

describe('owner feedback requests', () => {
  it('carry X-Account-Context, including the image download', async () => {
    installTransport()
    const calls: { path: string; init: RequestInit }[] = []
    vi.stubGlobal('fetch', vi.fn(async (path: string, init: RequestInit) => {
      calls.push({ path, init })
      if (init.method !== 'GET') return new Response(null, { status: 204 })
      if (path.includes('/images/')) return new Response(new Uint8Array([1]), { headers: { 'Content-Type': 'image/png' } })
      return new Response('{"count":0}', { headers: { 'Content-Type': 'application/json' } })
    }))

    await ownerFeedbackApi.unread()
    await ownerFeedbackApi.image('i1')
    await ownerFeedbackApi.removeImage('i1')
    await ownerFeedbackApi.removeAllImages('t1')
    await ownerFeedbackApi.close('t1')
    await ownerFeedbackApi.reopen('t1')
    await ownerFeedbackApi.remove('t1')

    expect(calls.map((call) => `${call.init.method} ${call.path}`)).toEqual([
      'GET /api/system/feedback/unread', 'GET /api/system/feedback/images/i1', 'DELETE /api/system/feedback/images/i1',
      'DELETE /api/system/feedback/tickets/t1/images', 'POST /api/system/feedback/tickets/t1/close',
      'POST /api/system/feedback/tickets/t1/reopen', 'DELETE /api/system/feedback/tickets/t1'])
    for (const call of calls) {
      expect((call.init.headers as Record<string, string>)['X-Account-Context']).toBe('ctx-1')
    }
  })
})
