import { mount } from '@vue/test-utils'
import { defineComponent, effectScope, h, KeepAlive, reactive, ref, type Ref } from 'vue'
import { afterEach, describe, expect, it } from 'vitest'
import { connection } from '@/api/accountSession'
import type { SharedSyncOperations } from '@/sync/provideSyncOperations'
import { registerRefreshActivity, useAccountStatus, useRefreshActivity } from './accountStatus'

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
    const { stop } = registerRefreshActivity(updating, ref(false))
    expect(s.status.value).toBe('running')
    updating.value = false
    expect(s.status.value).toBe('current')
    stop()
  })

  it('isAProblemAfterAFailedRefreshUntilItIsWithdrawn', () => {
    connection.phase = 'connected'
    const s = status()
    const failed = ref(true)
    const { stop } = registerRefreshActivity(ref(false), failed)
    expect(s.status.value).toBe('problem')
    stop()
    expect(s.status.value).toBe('current')
    account.status = { state: 'FAILED' }
    expect(s.status.value).toBe('problem')
  })

  it('keepsAPageScopedTaskVisibleAfterItsPageUnmounted', () => {
    connection.phase = 'connected'
    const s = status()
    const { stop } = registerRefreshActivity(ref(false), ref(false))
    stop() // the page is gone; only the shell-tracked task remains
    bank.isBusy = true
    expect(s.status.value).toBe('running')
    bank.isBusy = false
    bank.status = { state: 'FAILED' }
    expect(s.status.value).toBe('problem')
  })
})

describe('useRefreshActivity in a KeepAlive page', () => {
  function pages() {
    const succeeded: Record<string, () => void> = {}
    const states: Record<string, { updating: Ref<boolean>; failed: Ref<boolean> }> = {
      a: { updating: ref(false), failed: ref(false) },
      b: { updating: ref(false), failed: ref(false) }
    }
    const make = (name: string) => defineComponent({
      name,
      setup() { succeeded[name] = useRefreshActivity(states[name]!.updating, states[name]!.failed); return () => h('div', name) }
    })
    const A = make('a')
    const B = make('b')
    const shown = ref<'a' | 'b'>('a')
    const wrapper = mount(defineComponent({ setup: () => () => h(KeepAlive, null, { default: () => h(shown.value === 'a' ? A : B) }) }))
    const go = async (to: 'a' | 'b') => { shown.value = to; await wrapper.vm.$nextTick() }
    return { states, succeeded, go, wrapper }
  }

  it('withdrawsAFailureOnDeactivationAndRestoresItWhileItIsStillCurrent', async () => {
    connection.phase = 'connected'
    const s = status()
    const { states, go, wrapper } = pages()
    states.a!.failed.value = true
    expect(s.status.value).toBe('problem')
    await go('b')
    expect(s.status.value).toBe('current')
    await go('a')
    expect(s.status.value).toBe('problem')
    wrapper.unmount()
    expect(s.status.value).toBe('current')
  })

  it('keepsTrackingARefreshThatEndsWhileThePageIsCached', async () => {
    connection.phase = 'connected'
    const s = status()
    const { states, go, wrapper } = pages()
    states.a!.updating.value = true
    await go('b')
    states.a!.updating.value = false
    states.a!.failed.value = true
    expect(s.status.value).toBe('current')
    await go('a')
    expect(s.status.value).toBe('problem')
    wrapper.unmount()
  })

  it('clearsAFailureOnceALaterRefreshSucceedsAnywhere', async () => {
    connection.phase = 'connected'
    const s = status()
    const { states, succeeded, go, wrapper } = pages()
    states.a!.failed.value = true
    await go('b')
    states.b!.updating.value = true
    states.b!.updating.value = false
    succeeded.b!()
    expect(s.status.value).toBe('current')
    await go('a')
    expect(s.status.value).toBe('current')
    wrapper.unmount()
  })

  it('keepsAnotherPagesFailureWhenARefreshIsAbandonedWithoutSucceeding', async () => {
    connection.phase = 'connected'
    const s = status()
    const { states, go, wrapper } = pages()
    states.a!.failed.value = true
    await go('b')
    states.b!.updating.value = true
    await go('a')
    states.b!.updating.value = false // abandoned on leaving: neither success nor failure
    expect(s.status.value).toBe('problem')
    wrapper.unmount()
  })
})
