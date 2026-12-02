import { effectScope, reactive, ref } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'
import { connection } from '@/api/accountSession'
import type { SharedSyncOperations } from '@/sync/provideSyncOperations'
import { registerRefreshActivity, useAccountStatus } from './accountStatus'

const account = reactive({ key: 'ACCOUNT_SYNC', isBusy: false, submissionError: null as string | null, lookupError: null as string | null, status: null as { state: string } | null })
const bank = reactive({ key: 'BANK_SYNC', isBusy: false, submissionError: null as string | null, lookupError: null as string | null, status: null as { state: string } | null })
const sync = { operations: [account, bank] } as unknown as SharedSyncOperations

function status() { return effectScope().run(() => useAccountStatus(sync))! }

afterEach(() => {
  Object.assign(connection, { phase: 'disconnected', error: null, errorIsDefinitive: false, accountName: null })
  Object.assign(account, { isBusy: false, submissionError: null, lookupError: null, status: null })
  Object.assign(bank, { isBusy: false, submissionError: null, lookupError: null, status: null })
})

describe('useAccountStatus', () => {
  it('hasNoStatusWithoutAKeyAndProblemAfterARejectedKey', () => {
    const s = status()
    expect(s.status.value).toBe('none')
    connection.error = 'Key refused'
    connection.errorIsDefinitive = true
    expect(s.status.value).toBe('problem')
  })

  it('isCurrentWhenConnectedAndIdle', () => {
    connection.phase = 'connected'
    expect(status().status.value).toBe('current')
  })

  it('isRunningWhileTheAccountTaskOrAScreenRefreshRuns', () => {
    connection.phase = 'connected'
    const s = status()
    account.isBusy = true
    expect(s.status.value).toBe('running')
    account.isBusy = false
    const updating = ref(true)
    const stop = registerRefreshActivity(updating, ref(false))
    expect(s.status.value).toBe('running')
    updating.value = false
    expect(s.status.value).toBe('current')
    stop()
  })

  it('isAProblemAfterAFailedRefreshUntilItIsWithdrawn', () => {
    connection.phase = 'connected'
    const s = status()
    const failed = ref(true)
    const stop = registerRefreshActivity(ref(false), failed)
    expect(s.status.value).toBe('problem')
    stop()
    expect(s.status.value).toBe('current')
    account.status = { state: 'FAILED' }
    expect(s.status.value).toBe('problem')
  })

  it('keepsAPageScopedTaskVisibleAfterItsPageUnmounted', () => {
    connection.phase = 'connected'
    const s = status()
    const stop = registerRefreshActivity(ref(false), ref(false))
    stop() // the page is gone; only the shell-tracked task remains
    bank.isBusy = true
    expect(s.status.value).toBe('running')
    bank.isBusy = false
    bank.status = { state: 'FAILED' }
    expect(s.status.value).toBe('problem')
  })
})
