import { mount } from '@vue/test-utils'
import { describe, expect, it } from 'vitest'
import type { SyncTaskStatus } from '@/api/types'
import { formatInstant } from '../formatInstant'
import OwnerCatalogControl from '../OwnerCatalogControl.vue'
import type { SyncOperationView } from '../useSyncOperations'

/** Expected text is computed by the same formatter, so the tests do not depend on the machine zone. */
const SUBMITTED = '2026-11-28T07:12:03Z'
const STARTED = '2026-11-28T07:12:04Z'

function view(status: Partial<SyncTaskStatus>): SyncOperationView {
  return {
    key: 'FULL_ITEM_CATALOG', label: 'Items', isSubmitting: false, isTracking: false, isBusy: false,
    taskId: 'task-1', status: { taskId: 'task-1', operation: 'FULL_ITEM_CATALOG', state: 'RUNNING',
      submittedAt: SUBMITTED, startedAt: STARTED, finishedAt: null, failure: null, ...status },
    submissionError: null, submissionCode: null, submissionStatus: null, lookupError: null
  } as unknown as SyncOperationView
}

function mountControl(status: Partial<SyncTaskStatus>) {
  return mount(OwnerCatalogControl, {
    props: { operation: view(status), title: 'Items', description: 'd', noun: 'items', unknownMeaning: 'unknown' }
  })
}

describe('task detail timestamps of an owner operation', () => {
  it('showsLocalTimeWithTheTransportValueInDatetimeAndTitle', () => {
    const wrapper = mountControl({})
    const [first, second, ...rest] = wrapper.findAll('details time')
    expect(rest).toHaveLength(0)
    expect(first!.text()).toBe(formatInstant(SUBMITTED))
    expect(first!.text()).not.toBe(SUBMITTED)
    expect(first!.attributes('datetime')).toBe(SUBMITTED)
    expect(first!.attributes('title')).toBe(SUBMITTED)
    expect(second!.attributes('datetime')).toBe(STARTED)
    expect(wrapper.find('details').text()).not.toContain('Finished')
  })

  it('showsAnUnparsableValueUnchanged', () => {
    const wrapper = mountControl({ submittedAt: 'garbled' })
    const time = wrapper.find('details time')
    expect(time.text()).toBe('garbled')
    expect(time.attributes('title')).toBe('garbled')
  })
})
