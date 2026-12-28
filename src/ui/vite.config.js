import { readFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import { defineConfig } from 'vite'

// The styles of Carbon load their fonts from a server of IBM. The page permits only its own service, thus it uses the fonts of the computer.
const noRemoteFonts = { name: 'no-remote-fonts', enforce: 'pre', transform: (code, id) => /carbon-components-svelte.*\.css/.test(id) ? code.replace(/@font-face\s*{[^}]*}/g, '') : null }

// A color that Carbon does not supply has no effect in the browser and causes no message there. Thus the build stops.
const knownColors = { name: 'known-colors', enforce: 'pre', transform(code, id) {
  if (!/src\/ui\/(packages\/\w+\/)?style\.css/.test(id)) return
  const carbon = readFileSync(new URL('node_modules/carbon-components-svelte/css/all.css', import.meta.url), 'utf8')
  const unknown = [...new Set(code.match(/--cds-[a-z0-9-]+/g))].filter((name) => !carbon.includes(`${name}:`))
  if (unknown.length) this.error(`Carbon does not supply ${unknown.join(', ')}.`)
} }

// The development server puts the styles into the page as text, and the policy of the page rejects this. The page that a user gets keeps its strict policy.
const stylesWhileWriting = { name: 'styles-while-writing', apply: 'serve', transformIndexHtml: (html) => html.replace("style-src 'self'", "style-src 'self' 'unsafe-inline'") }

const SERVICE = process.env.NMM ?? 'http://localhost:8080'

// An address with two parts is a function of a dataset. Thus all files are at the first level.
const output = { entryFileNames: '[name]-[hash].js', chunkFileNames: '[name]-[hash].js', assetFileNames: '[name]-[hash][extname]' }

export default defineConfig({
  root: fileURLToPath(new URL('.', import.meta.url)),
  // The components of Carbon send events in the form of Svelte 4.
  plugins: [noRemoteFonts, knownColors, stylesWhileWriting, svelte({ onwarn: (warning, show) => warning.code === 'event_directive_deprecated' || show(warning) })],
  build: {
    outDir: fileURLToPath(new URL('../../dist/ui', import.meta.url)),
    emptyOutDir: true,
    modulePreload: { polyfill: false },
    assetsInlineLimit: 0,
    rollupOptions: { output },
    // The licenses of the libraries require their text next to the program.
    license: { fileName: 'licenses.md' },
    // The library for the map has 1 MB. It loads only if there is a map.
    chunkSizeWarningLimit: 1200,
  },
  worker: { format: 'es', rollupOptions: { output } },
  // While you write the pages, the requests for data go to a service that already operates.
  server: { proxy: { '^/(map\\.pmtiles|(datasets|modules|calculations|session|notice|settings|permissions|logout)($|[/?])|[^/@.]+/(version|sparql|models|context|cimxml|schemas|scenarios?|time-resolutions|shacl|update|data|profiles|rule-sets|validations|vocabulary-check|change-sets|projects|names|calculations)($|[/?]))': { target: SERVICE, changeOrigin: true, headers: { Origin: SERVICE } } } },
})
