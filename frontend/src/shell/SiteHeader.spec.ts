import { mount } from '@vue/test-utils'
import { describe, expect, it, vi } from 'vitest'
import { DESTINATIONS } from './destinations'
import SiteHeader from './SiteHeader.vue'
import type { AccountStatus } from './accountStatus'

function header(accountStatus: AccountStatus, accountName: string | null = 'Alice.1234', currentId = 'crafting', syncActivity: string | null = null, feedbackUnread = 0) {
  return mount(SiteHeader, {
    props: { destinations: DESTINATIONS, currentId: currentId as never, syncActivity, accountStatus, accountName, feedbackUnread }
  })
}

describe('SiteHeader mail overlay', () => {
  it('showsTheEnvelopeAndNamesItForCountAboveZeroOnly', () => {
    const shown = header('current', 'Alice.1234', 'crafting', null, 2).find('[data-test="nav-synchronization"]')
    expect(shown.find('[data-test="account-mail-overlay"]').exists()).toBe(true)
    expect(shown.attributes('aria-label')).toBe('Account: Alice.1234 · New reply')
    expect(shown.find('[data-test="account-status-dot"]').exists()).toBe(true)
    const hidden = header('current', 'Alice.1234', 'crafting', null, 0).find('[data-test="nav-synchronization"]')
    expect(hidden.find('[data-test="account-mail-overlay"]').exists()).toBe(false)
    expect(hidden.attributes('aria-label')).toBe('Account: Alice.1234')
  })

  it('createsNoTimer', () => {
    const interval = vi.spyOn(window, 'setInterval')
    const timeout = vi.spyOn(window, 'setTimeout')
    header('current', 'Alice.1234', 'crafting', null, 3)
    expect(interval).not.toHaveBeenCalled()
    expect(timeout).not.toHaveBeenCalled()
    vi.restoreAllMocks()
  })
})

describe('SiteHeader account icon', () => {
  it('hasNoSystemStatusTabAndOffersTheAccountIconAsTheLastLink', () => {
    const wrapper = header('current')
    const tabs = wrapper.findAll('.site-nav__list a')
    expect(tabs.map((tab) => tab.text())).not.toContain('System Status')
    expect(tabs.map((tab) => tab.attributes('href'))).not.toContain('#/synchronization')
    const links = wrapper.findAll('[data-test="screen-nav"] a')
    expect(links[links.length - 1]!.attributes('href')).toBe('#/synchronization')
    expect(links[links.length - 1]!.find('svg').exists()).toBe(true)
  })

  it('withoutAKeyReadsConnectWithNoDot', () => {
    const link = header('none', null).find('[data-test="nav-synchronization"]')
    expect(link.attributes('aria-label')).toBe('Connect')
    expect(link.attributes('title')).toBe('Connect')
    expect(link.text()).toBe('Connect')
    expect(link.find('[data-test="account-status-dot"]').exists()).toBe(false)
  })

  it.each([
    ['current', 'account-dot--current', 'account data is current'],
    ['running', 'account-dot--running', 'refreshing account data'],
    ['problem', 'account-dot--problem', 'there is a problem with the account']
  ] as const)('showsTheDotAndItsTextEquivalentWhen_%s', (status, dotClass, text) => {
    const link = header(status).find('[data-test="nav-synchronization"]')
    expect(link.attributes('aria-label')).toBe('Account: Alice.1234')
    expect(link.attributes('title')).toBe('Account: Alice.1234')
    expect(link.text()).not.toContain('Alice.1234')
    expect(link.find('[data-test="account-status-dot"]').classes()).toContain(dotClass)
    expect(link.find('[data-test="account-status-text"]').text()).toContain(text)
    expect(link.attributes('aria-describedby')).toBe('account-status-text')
  })

  it('isTheActiveDestinationOnlyOnTheStatusPage', () => {
    expect(header('current', 'A', 'synchronization').find('[data-test="nav-synchronization"]').attributes('aria-current')).toBe('page')
    expect(header('current', 'A', 'crafting').find('[data-test="nav-synchronization"]').attributes('aria-current')).toBeUndefined()
  })

  it('keepsTheTrackedTaskActivityOnTheAccountLink', () => {
    const wrapper = header('running', 'A', 'crafting', '1 task running')
    expect(wrapper.find('[data-test="nav-synchronization"] [data-test="nav-sync-activity"]').text()).toBe('1 task running')
    expect(wrapper.get('[data-test="nav-synchronization"]').attributes('title')).toContain('1 task running')
  })

  it('emitsNavigateOnAPlainClick', async () => {
    const wrapper = header('current')
    await wrapper.find('[data-test="nav-synchronization"]').trigger('click')
    expect(wrapper.emitted('navigate')).toEqual([['synchronization']])
  })
})
