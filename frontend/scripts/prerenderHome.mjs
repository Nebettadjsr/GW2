/**
 * Pure helpers of the Home prerender step. Server-rendered Vue markup carries `style="..."` for
 * `v-show` and bound styles, which the page's CSP (`style-src 'self'`) blocks in static HTML. Each
 * distinct declaration list therefore becomes a class in a generated stylesheet.
 */
import { createHash } from 'node:crypto'

const TAG = /<[a-zA-Z][^<>]*>/g
const STYLE_ATTRIBUTE = /\s+style="([^"]*)"/
const CLASS_ATTRIBUTE = /\sclass="([^"]*)"/

function decodeAttribute(value) {
  return value.replaceAll('&quot;', '"').replaceAll('&#39;', "'").replaceAll('&lt;', '<').replaceAll('&gt;', '>').replaceAll('&amp;', '&')
}

/** Returns the markup without `style` attributes and the stylesheet that replaces them. */
export function externalizeInlineStyles(html) {
  const rules = new Map()
  const markup = html.replace(TAG, (tag) => {
    const style = STYLE_ATTRIBUTE.exec(tag)
    if (style === null) return tag
    const declarations = decodeAttribute(style[1]).trim().replace(/;$/, '')
    if (declarations === '') return tag.replace(STYLE_ATTRIBUTE, '')
    const name = `prerender-${createHash('sha256').update(declarations).digest('hex').slice(0, 8)}`
    // `!important` keeps the inline style's precedence over component rules such as `display: grid`.
    rules.set(name, `.${name}{${declarations.split(';').map(part => `${part.trim()} !important`).join(';')}}`)
    const withoutStyle = tag.replace(STYLE_ATTRIBUTE, '')
    return CLASS_ATTRIBUTE.test(withoutStyle)
      ? withoutStyle.replace(CLASS_ATTRIBUTE, (_, classes) => ` class="${classes} ${name}"`)
      : withoutStyle.replace(/^<([a-zA-Z][^\s/>]*)/, `<$1 class="${name}"`)
  })
  return { markup, css: [...rules.values()].join('\n') + '\n' }
}

/**
 * Render-blocking guard (a same-origin file, because the CSP forbids inline scripts). Tool bookmarks
 * such as `/#/crafting` are served this document, so a `#/...` hash marks `<html>`; the stylesheet then
 * keeps the prerendered Home hidden until the app mounts and replaces it. Home itself has no such hash.
 */
export const GUARD_SCRIPT = "if (location.hash.indexOf('#/') === 0) document.documentElement.className += ' tool-route';\n"

/** The rule that hides the prerendered Home for a tool bookmark; `display: contents` keeps the wrapper out of layout. */
export const GUARD_CSS = '.prerendered-home{display:contents}\nhtml.tool-route .prerendered-home{display:none}\n'

/** Puts the rendered markup into the empty `#app` and links the generated stylesheet and guard. */
export function injectPrerender(welcomeHtml, markup, stylesheetHref, guardHref) {
  const empty = '<div id="app"></div>'
  if (!welcomeHtml.includes(empty)) throw new Error('welcome.html has no empty #app to prerender into')
  const link = `<link rel="stylesheet" crossorigin href="${stylesheetHref}">`
  return welcomeHtml
    .replace(empty, `<div id="app"><div class="prerendered-home">${markup}</div></div>`)
    .replace('</head>', `    ${link}\n    <script src="${guardHref}"></script>\n  </head>`)
}
