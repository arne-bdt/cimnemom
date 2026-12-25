import { readdirSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { defineConfig } from 'vitest/config'

// The unit tests use the packages of the web interface without an installation of its libraries.
const packages = new URL('src/ui/packages/', import.meta.url)
export default defineConfig({ resolve: { alias: readdirSync(packages).map((name) => ({ find: new RegExp(`^@cimnemom/${name}$`), replacement: fileURLToPath(new URL(`${name}/index.js`, packages)) })) } })
