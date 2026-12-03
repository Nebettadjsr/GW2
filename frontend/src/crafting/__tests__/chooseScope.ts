import type { VueWrapper } from '@vue/test-utils'

/** Opens the shared character/discipline list and picks one entry, as a user does with the mouse. */
export async function chooseScope(wrapper: Pick<VueWrapper, 'get'>, testId: string, optionId: string): Promise<void> {
  await wrapper.get(`[data-test="${testId}"]`).trigger('click')
  await wrapper.get(`[data-test="${testId}-list"] [data-scope-option-id="${optionId}"]`).trigger('click')
}

/** The entry id the selector currently shows as chosen. */
export function scopeValue(wrapper: Pick<VueWrapper, 'get'>, testId: string): string {
  return wrapper.get(`[data-test="${testId}"]`).attributes('data-value') ?? ''
}
