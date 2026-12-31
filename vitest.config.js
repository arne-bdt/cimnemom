import { readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { compile, compileModule } from 'svelte/compiler'
import { defineConfig } from 'vitest/config'

// The unit tests use the packages of the web interface without an installation of its libraries.
const packages = new URL('src/ui/packages/', import.meta.url)
const alias = readdirSync(packages).flatMap((name) => [{ find: new RegExp(`^@cimnemom/${name}$`), replacement: fileURLToPath(new URL(`${name}/index.js`, packages)) },
  // Also single files of a package, for example a component.
  { find: new RegExp(`^@cimnemom/${name}/`), replacement: fileURLToPath(new URL(`${name}/`, packages)) }])

// The tests in tests/ui/components show complete pages in happy-dom. The unit tests have no installation of Carbon, thus simple HTML fields take its place.
const ownFile = (path) => fileURLToPath(new URL(path, import.meta.url))
// The pages and the tests must use the same copy of Svelte, and its form for the browser.
const SVELTE = { svelte: 'index-client.js', 'svelte/legacy': 'legacy/legacy-client.js', 'svelte/reactivity': 'reactivity/index-client.js', 'svelte/store': 'store/index-client.js',
  'svelte/internal/client': 'internal/client/index.js', 'svelte/internal/disclose-version': 'internal/disclose-version.js', 'svelte/internal/flags/legacy': 'internal/flags/legacy.js' }
alias.push({ find: /^carbon-components-svelte$/, replacement: ownFile('tests/ui/components/carbon.js') },
  ...Object.entries(SVELTE).map(([name, file]) => ({ find: new RegExp(`^${name}$`), replacement: ownFile(`node_modules/svelte/src/${file}`) })))
/** Compile the components and the files with runes. */
const svelte = { name: 'svelte', enforce: 'pre', transform(code, id) {
  if (!/\/(src|tests)\/ui\/(?!node_modules)/.test(id)) return null
  if (id.endsWith('.svelte')) return compile(code, { filename: id, generate: 'client', css: 'external' }).js
  return id.endsWith('.svelte.js') ? compileModule(code, { filename: id, generate: 'client' }).js : null
} }

// Only "npm run test:coverage" uses this. A file that no test loads counts as 0 %.
// The components of Svelte are absent: only some of them have a test without a browser.
const coverage = {
  include: ['src/book/lib/**/*.js', 'src/ui/{lib,packages}/**/*.js', 'src/checks/*.mjs'],
  reporter: ['lcovonly', 'html'],
  reportsDirectory: 'dist/coverage/javascript',
}
// The first test of a file loads its libraries. With other programs on the computer, this can need more than the usual 5 seconds.
export default defineConfig({ plugins: [svelte], resolve: { alias, conditions: ['browser'] }, test: { coverage, testTimeout: 30_000 } })
