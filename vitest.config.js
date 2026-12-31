import { readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vitest/config'

// The unit tests use the packages of the web interface without an installation of its libraries.
const packages = new URL('src/ui/packages/', import.meta.url)
const alias = readdirSync(packages).map((name) => ({ find: new RegExp(`^@cimnemom/${name}$`), replacement: fileURLToPath(new URL(`${name}/index.js`, packages)) }))

// Only "npm run test:coverage" uses this. A file that no test loads counts as 0 %.
// The components of Svelte are absent: the unit tests cannot compile them.
const coverage = {
  include: ['src/book/lib/**/*.js', 'src/ui/{lib,packages}/**/*.js', 'src/checks/*.mjs'],
  reporter: ['lcovonly', 'html'],
  reportsDirectory: 'dist/coverage/javascript',
}
// The first test of a file loads its libraries. With other programs on the computer, this can need more than the usual 5 seconds.
export default defineConfig({ resolve: { alias }, test: { coverage, testTimeout: 30_000 } })
