import { fileURLToPath } from 'node:url'
import { svelte } from '@sveltejs/vite-plugin-svelte'
import { defineConfig } from 'vite'

// The styles of Carbon load their fonts from a server of IBM. The page permits only its own service, thus it uses the fonts of the computer.
const noRemoteFonts = { name: 'no-remote-fonts', enforce: 'pre', transform: (code, id) => /carbon-components-svelte.*\.css/.test(id) ? code.replace(/@font-face\s*{[^}]*}/g, '') : null }

const SERVICE = process.env.NMM ?? 'http://localhost:8080'

export default defineConfig({
  root: fileURLToPath(new URL('.', import.meta.url)),
  // The components of Carbon send events in the form of Svelte 4.
  plugins: [noRemoteFonts, svelte({ onwarn: (warning, show) => warning.code === 'event_directive_deprecated' || show(warning) })],
  build: {
    outDir: fileURLToPath(new URL('../../dist/ui', import.meta.url)),
    emptyOutDir: true,
    modulePreload: { polyfill: false },
    assetsInlineLimit: 0,
    // An address with two parts is a function of a dataset. Thus all files are at the first level.
    rollupOptions: { output: { entryFileNames: '[name]-[hash].js', chunkFileNames: '[name]-[hash].js', assetFileNames: '[name]-[hash][extname]' } },
  },
  // While you write the pages, the requests for data go to a service that already operates.
  server: { proxy: { '^/(datasets|[^/@.]+/(version|sparql|models|context|cimxml|schemas))': { target: SERVICE, changeOrigin: true, headers: { Origin: SERVICE } } } },
})
