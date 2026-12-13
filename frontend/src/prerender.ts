import { createSSRApp, h } from 'vue'
import { renderToString } from 'vue/server-renderer'
import HomeScreen from './home/HomeScreen.vue'
import { DESTINATIONS } from './shell/destinations'
import SiteFooter from './shell/SiteFooter.vue'
import SiteHeader from './shell/SiteHeader.vue'

/**
 * Build-time entry (see `scripts/prerender-home.mjs`): renders the Home page a visitor without a
 * key sees, so `welcome.html` carries its text before any script runs. It mirrors the shell parts of
 * `AccountWorkspace.vue` (skip link, header, `main`, footer) and uses the real components, so a text
 * change in them follows on the next build. Nothing here runs in the browser.
 */
export async function renderHome(): Promise<string> {
  const app = createSSRApp({
    render: () => [
      h('a', { class: 'skip-link', href: '#main-content' }, 'Skip to page content'),
      h(SiteHeader, {
        destinations: DESTINATIONS,
        currentId: 'home',
        syncActivity: null,
        accountStatus: 'none',
        accountName: null,
        feedbackUnread: 0
      }),
      h('main', { id: 'main-content', class: 'page', tabindex: -1 }, [h(HomeScreen)]),
      h(SiteFooter, { currentId: 'home' })
    ]
  })
  return renderToString(app)
}
