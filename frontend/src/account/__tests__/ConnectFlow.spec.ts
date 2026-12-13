import { flushPromises, mount, type VueWrapper } from '@vue/test-utils'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { connection, installAccountSession, resetAccountSession } from '@/api/accountSession'
import { installAccountTransport } from '@/api/http'
import { clearDraft } from '@/account/keyDraft'
import { closeDialog, connectFlow, dismissToast, TOAST_MS } from '@/account/connectFlow'
import { selectorOptions } from '@/crafting/__tests__/fixtures'

/**
 * The explicit-Connect experience (STORY-WEB-478): the checking dialog, the welcome, the welcome-back
 * toast, the shared refresh task and the permissions row, at the network boundary.
 */
const ALL = ['account', 'builds', 'characters', 'inventories', 'progression', 'tradingpost', 'unlocks', 'wallet']
const TASK = { taskId: 't1', operation: 'ACCOUNT_SYNC', state: 'RUNNING', submittedAt: 'x', startedAt: 'x', finishedAt: null, failure: null }

let wrapper: VueWrapper | null = null
let requests: Array<{ path: string; method: string }>
let session: () => Response | Promise<Response>
let selectorPending: boolean

function json(body: unknown, status = 200, headers: Record<string, string> = {}): Response {
  return new Response(JSON.stringify(body), { status, headers: { 'Content-Type': 'application/json', ...headers } })
}

function proof(extra: Record<string, unknown> = {}, grants: string[] = ALL): Response {
  return json(
    { accountId: 'g-1', accessContext: 'ctx', expiresAt: '2099-01-01T00:00:00Z', grants, accountName: 'Ana.1234', ...extra },
    200,
    { 'X-Account-Max-Age-Ms': '900000' }
  )
}

async function open(hash = '#/synchronization'): Promise<VueWrapper> {
  window.history.replaceState(null, '', `/${hash}`)
  const App = (await import('../../App.vue')).default
  wrapper = mount(App, { attachTo: document.body })
  await flushPromises()
  return wrapper
}

async function connect(app: VueWrapper): Promise<void> {
  await app.get('[data-test="api-key-input"]').setValue('KEY')
  await app.get('form.connection-panel__form').trigger('submit')
  await flushPromises()
}

beforeEach(() => {
  HTMLDialogElement.prototype.showModal = function (this: HTMLDialogElement) { this.setAttribute('open', '') }
  HTMLDialogElement.prototype.close = function (this: HTMLDialogElement) { this.removeAttribute('open') }
  window.sessionStorage.clear()
  clearDraft()
  closeDialog()
  dismissToast()
  requests = []
  selectorPending = false
  session = () => proof({ visitor: 'NEW', refreshTaskId: 't1' })
  resetAccountSession()
  installAccountSession()
  vi.stubGlobal('fetch', vi.fn(async (input: string, init?: RequestInit) => {
    requests.push({ path: input, method: init?.method ?? 'GET' })
    if (input === '/api/session') return session()
    if (input === '/api/sync/tasks/t1') return json(TASK)
    if (input === '/api/crafting/selector-options') {
      return selectorPending
        ? json({ defaultScopeKind: 'ALL', disciplines: [], characterOptionCount: null, characterOptions: null }, 202)
        : json(selectorOptions)
    }
    return json({ error: 'NOT_FOUND', message: input }, 404)
  }))
})

afterEach(() => {
  wrapper?.unmount()
  wrapper = null
  installAccountTransport(null)
  resetAccountSession()
  vi.unstubAllGlobals()
  vi.useRealTimers()
})

describe('connect dialog', () => {
  it('opens at once with "Checking your key…" and closes with the existing error and focus on the input when refused', async () => {
    let answer: (response: Response) => void = () => undefined
    session = () => new Promise<Response>((resolve) => { answer = resolve })
    const app = await open()
    await app.get('[data-test="api-key-input"]').setValue('KEY')
    await app.get('form.connection-panel__form').trigger('submit')
    await flushPromises()

    const dialog = document.querySelector('[data-test="connect-dialog"]')
    expect(dialog?.textContent).toContain('Checking your key…')
    expect(dialog?.hasAttribute('open')).toBe(true)
    dialog?.dispatchEvent(new Event('cancel', { cancelable: true }))
    await flushPromises()
    expect(document.querySelector('[data-test="connect-dialog"]')).not.toBeNull()

    answer(json({ error: 'INVALID_CREDENTIAL', message: 'no' }, 401))
    await flushPromises()
    expect(document.querySelector('[data-test="connect-dialog"]')).toBeNull()
    expect(app.get('[data-test="connection-error"]').text()).toContain('The GW2 API key was not accepted.')
    expect(document.activeElement?.id).toBe('gw2-api-key')
  })

  it('does not appear for the restore of a retained key, whatever the answer says', async () => {
    window.sessionStorage.setItem('gw2.apiKey', 'KEY')
    await open()
    expect(requests.some((request) => request.path === '/api/session')).toBe(true)
    expect(connection.phase).toBe('connected')
    expect(connectFlow.stage).toBe('closed')
    expect(document.querySelector('[data-test="welcome-dialog"]')).toBeNull()
    expect(document.querySelector('[data-test="welcome-toast"]')).toBeNull()
  })
})

describe('welcome back toast', () => {
  it('greets a fresh returning player without the update suffix, outside the layout, and disappears after 4 s', async () => {
    session = () => proof({ visitor: 'RETURNING_FRESH', refreshTaskId: null })
    const app = await open()
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] })
    await connect(app)

    const toast = document.querySelector<HTMLElement>('[data-test="welcome-toast"]')!
    expect(toast.textContent).toContain('Welcome back, Ana.1234')
    expect(toast.textContent).not.toContain('updating your data')
    expect(toast.getAttribute('role')).toBe('status')
    expect(document.querySelector('main')?.contains(toast)).toBe(false)
    expect(getComputedStyle(toast).position).toBe('fixed')
    expect(document.querySelector('[data-test="connect-dialog"]')).toBeNull()

    await vi.advanceTimersByTimeAsync(TOAST_MS - 1)
    expect(document.querySelector('[data-test="welcome-toast"]')).not.toBeNull()
    await vi.advanceTimersByTimeAsync(1)
    expect(document.querySelector('[data-test="welcome-toast"]')).toBeNull()
  })

  it('adds " · updating your data" for a stale visit that started a refresh and can be dismissed', async () => {
    session = () => proof({ visitor: 'RETURNING_STALE', refreshTaskId: 't1' })
    const app = await open()
    await connect(app)
    expect(document.querySelector('[data-test="welcome-toast"]')?.textContent).toContain('Welcome back, Ana.1234 · updating your data')
    document.querySelector<HTMLElement>('[data-test="welcome-toast-dismiss"]')!.click()
    await flushPromises()
    expect(document.querySelector('[data-test="welcome-toast"]')).toBeNull()
  })

  it('shows neither welcome nor toast when the answer has no visitor', async () => {
    session = () => proof({})
    const app = await open()
    await connect(app)
    expect(document.querySelector('[data-test="connect-dialog"]')).toBeNull()
    expect(document.querySelector('[data-test="welcome-dialog"]')).toBeNull()
    expect(document.querySelector('[data-test="welcome-toast"]')).toBeNull()
    expect(document.activeElement?.hasAttribute('data-page-heading')).toBe(true)
  })
})

describe('welcome for a new player', () => {
  it('shows name, lead and three rows with the configured minutes, and closes with Got it or Escape', async () => {
    const app = await open()
    await connect(app)

    const welcome = document.querySelector('[data-test="welcome-dialog"]')!
    expect(welcome.querySelector('h2')?.textContent?.trim()).toBe('Welcome, Ana.1234!')
    expect(welcome.querySelector('[data-test="welcome-lead"]')?.textContent).toBe(
      "We're fetching your account data from the GW2 API now. This takes a few minutes the first time – the GW2 API sets the pace."
    )
    expect(welcome.querySelectorAll('[data-test="welcome-rows"] li')).toHaveLength(3)
    expect(welcome.querySelector('.connect-flow__dot')).not.toBeNull()
    expect(welcome.querySelector('[data-test="welcome-refetch"]')?.textContent).toBe(
      'Data older than 15 minutes is fetched again automatically when you come back.'
    )
    expect(document.activeElement?.id).toBe('welcome-title')

    document.querySelector<HTMLElement>('[data-test="welcome-close"]')!.click()
    await flushPromises()
    expect(document.querySelector('[data-test="welcome-dialog"]')).toBeNull()
    expect(document.activeElement?.hasAttribute('data-page-heading')).toBe(true)
  })

  it('closes on an outside click, but not while the key is checked', async () => {
    const app = await open()
    await connect(app)
    const dialog = document.querySelector<HTMLDialogElement>('[data-test="welcome-dialog"]')!
    dialog.getBoundingClientRect = () => ({ left: 100, right: 300, top: 100, bottom: 300 }) as DOMRect
    dialog.dispatchEvent(new MouseEvent('click', { bubbles: true, clientX: 150, clientY: 150 }))
    await flushPromises()
    expect(document.querySelector('[data-test="welcome-dialog"]')).not.toBeNull()
    dialog.dispatchEvent(new MouseEvent('click', { bubbles: true, clientX: 5, clientY: 5 }))
    await flushPromises()
    expect(document.querySelector('[data-test="welcome-dialog"]')).toBeNull()
  })

  it('ignores an outside click while checking', async () => {
    session = () => new Promise<Response>(() => {})
    const app = await open()
    await app.get('[data-test="api-key-input"]').setValue('KEY')
    await app.get('form.connection-panel__form').trigger('submit')
    await flushPromises()
    const dialog = document.querySelector<HTMLDialogElement>('[data-test="connect-dialog"]')!
    dialog.getBoundingClientRect = () => ({ left: 100, right: 300, top: 100, bottom: 300 }) as DOMRect
    dialog.dispatchEvent(new MouseEvent('click', { bubbles: true, clientX: 5, clientY: 5 }))
    await flushPromises()
    expect(document.querySelector('[data-test="connect-dialog"]')).not.toBeNull()
  })

  it('closes on Escape, and without a refresh task says the data loads when a page opens', async () => {
    session = () => proof({ visitor: 'NEW', refreshTaskId: null })
    const app = await open()
    await connect(app)
    expect(document.querySelector('[data-test="welcome-lead"]')?.textContent).toBe('Your data loads when you open a page.')
    document.querySelector('[data-test="welcome-dialog"]')!.dispatchEvent(new Event('cancel', { cancelable: true }))
    await flushPromises()
    expect(document.querySelector('[data-test="welcome-dialog"]')).toBeNull()
  })
})

describe('shared refresh task', () => {
  it('is followed once, and Crafting Profit starts no second refresh while it runs', async () => {
    selectorPending = true
    const app = await open()
    await connect(app)
    const taskReads = () => requests.filter((request) => request.path === '/api/sync/tasks/t1').length
    expect(taskReads()).toBe(1)

    window.location.hash = '#/crafting'
    window.dispatchEvent(new HashChangeEvent('hashchange'))
    await flushPromises()

    expect(taskReads()).toBe(1)
    expect(requests.filter((request) => request.method === 'POST' && request.path.startsWith('/api/sync/'))).toEqual([])
    // Saved data is read first (only a first-ever sync, as here, then waits for the shared task).
    expect(requests.filter((request) => request.path === '/api/crafting/selector-options').length).toBe(1)
    // Not a blank page: the screen stands in its final frame, the header says Loading and nothing is asked.
    expect(app.find('[data-page-heading]').exists()).toBe(true)
    expect(app.find('[data-test="bootstrap-syncing"]').exists()).toBe(false)
    expect(app.find('[data-test="stale-loading"]').exists()).toBe(true)
    expect(app.find('[data-test="stale-refresh"]').attributes('disabled')).toBeDefined()
    expect(app.find('[data-test="calculation-controls"]').exists()).toBe(true)
    expect(app.find('[data-test="loading"]').exists()).toBe(true)
    expect(requests.filter((request) => request.path.startsWith('/api/crafting/profit')).length).toBe(0)
    expect(app.find('[data-test="page-buttons"] [data-test="stale-status"]').exists()).toBe(true)
    expect(app.find('[data-test="page-info"]').exists()).toBe(true)
  })
})

describe('saved data older than the refresh limit', () => {
  it('requests and renders the calculation although the session refresh never finishes', async () => {
    const app = await open()
    await connect(app)
    window.location.hash = '#/crafting'
    window.dispatchEvent(new HashChangeEvent('hashchange'))
    await flushPromises()

    // The task stays RUNNING for the whole test; the screen must not wait for it.
    expect(requests.some((request) => request.path.startsWith('/api/crafting/profit'))).toBe(true)
    expect(requests.filter((request) => request.method === 'POST' && request.path.startsWith('/api/sync/'))).toEqual([])
    expect(app.find('[data-test="bootstrap-syncing"]').exists()).toBe(false)
  })
})

describe('permissions row', () => {
  const rowOrder = () =>
    [...document.querySelectorAll('[data-test="permissions-row"] li')].map((li) => li.textContent?.replace(/\s+/g, ' ').trim())

  it('shows ✓/✗ for the seven permissions in order and exactly the lines of the missing ones', async () => {
    session = () => proof({ visitor: 'RETURNING_FRESH' }, ['account', 'inventories', 'characters', 'unlocks', 'progression', 'tradingpost'])
    const app = await open()
    await connect(app)

    expect(rowOrder()).toEqual([
      '✓ account granted', '✓ inventories granted', '✓ characters granted', '✓ unlocks granted',
      '✓ progression granted', '✗ wallet missing', '✗ builds missing'
    ])
    const lines = [...document.querySelectorAll('[data-test^="permission-missing-"]')].map((line) => line.textContent?.trim())
    expect(lines).toEqual([
      'Without wallet: your currency balances stay unknown.',
      'Without builds: no saved equipment or build templates.'
    ])
  })

  it('shows no line for a full key', async () => {
    session = () => proof({ visitor: 'RETURNING_FRESH' })
    const app = await open()
    await connect(app)
    expect(document.querySelectorAll('[data-test^="permission-missing-"]')).toHaveLength(0)
    expect(document.querySelectorAll('[data-test="permissions-row"] li')).toHaveLength(7)
  })

  it('is absent while not connected', async () => {
    await open()
    expect(document.querySelector('[data-test="permissions-row"]')).toBeNull()
  })
})
