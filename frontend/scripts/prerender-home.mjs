/**
 * Writes the rendered Home page into `dist/welcome.html` (STORY-WEB-489). Runs after `vite build`:
 * it builds `src/prerender.ts` for Node into a temporary directory (nothing of it is served), renders
 * the Home components and replaces the empty `#app`. The page then mounts as before.
 */
import { createHash } from 'node:crypto'
import { mkdtemp, readFile, rm, writeFile } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join, resolve } from 'node:path'
import { fileURLToPath, pathToFileURL } from 'node:url'
import vue from '@vitejs/plugin-vue'
import { build } from 'vite'
import { externalizeInlineStyles, GUARD_CSS, GUARD_SCRIPT, injectPrerender } from './prerenderHome.mjs'

const root = resolve(fileURLToPath(new URL('..', import.meta.url)))
const dist = join(root, 'dist')
const work = await mkdtemp(join(tmpdir(), 'gw2-prerender-'))

try {
  await build({
    root,
    configFile: false,
    logLevel: 'warn',
    plugins: [vue()],
    resolve: { alias: { '@': join(root, 'src') } },
    // Bundle vue too: the temporary directory has no node_modules to resolve it from.
    ssr: { noExternal: true },
    build: { ssr: join(root, 'src/prerender.ts'), outDir: work, emptyOutDir: true, copyPublicDir: false }
  })
  const { renderHome } = await import(pathToFileURL(join(work, 'prerender.js')).href)
  const { markup, css } = externalizeInlineStyles(await renderHome())
  const stylesheetCss = css + GUARD_CSS
  const hash = createHash('sha256').update(stylesheetCss + GUARD_SCRIPT).digest('hex').slice(0, 8)
  const stylesheet = `home-prerender-${hash}.css`
  await writeFile(join(dist, 'assets', stylesheet), stylesheetCss)
  const guard = `home-guard-${hash}.js`
  await writeFile(join(dist, 'assets', guard), GUARD_SCRIPT)
  const welcome = join(dist, 'welcome.html')
  await writeFile(welcome, injectPrerender(await readFile(welcome, 'utf8'), markup, `/assets/${stylesheet}`, `/assets/${guard}`))
} finally {
  await rm(work, { recursive: true, force: true })
}
