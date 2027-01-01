import { svelte } from '@sveltejs/vite-plugin-svelte'
import { defineConfig } from 'vite'

// The styles of Carbon load their fonts from a server of IBM. The pages use only their own server, thus they use the fonts of the computer.
const noRemoteFonts = { name: 'no-remote-fonts', enforce: 'pre', transform: (code, id) => /carbon-components-svelte.*\.css/.test(id) ? code.replace(/@font-face\s*{[^}]*}/g, '') : null }
// The development server puts the styles into the page as text, and the policy of the page rejects this.
const stylesWhileWriting = { name: 'styles-while-writing', apply: 'serve', transformIndexHtml: (html) => html.replace("style-src 'self'", "style-src 'self' 'unsafe-inline'") }

export default defineConfig({
  plugins: [noRemoteFonts, stylesWhileWriting, svelte({
    // A warning, for example about the accessibility, stops the build. The parts of Carbon send events in the form of Svelte 4.
    onwarn(warning) {
      if (warning.code !== 'event_directive_deprecated' && !warning.filename.includes('node_modules')) throw new Error(`${warning.filename}:${warning.start?.line}: ${warning.message}`)
    },
  })],
  build: {
    assetsInlineLimit: 0,
    modulePreload: { polyfill: false },
    // The licenses of the libraries require their text next to the program.
    license: { fileName: 'licenses.md' },
  },
  // While you write the pages, the data comes from a program that already operates.
  server: { proxy: { '/api': process.env.CIMNEMOM ?? 'http://localhost:8080' } },
})
