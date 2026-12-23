import { fileURLToPath } from 'node:url'

const root = (path) => fileURLToPath(new URL(`../../../${path}`, import.meta.url))

export default {
  title: 'Semantic Guide for CIM/CGMES',
  description: 'An interactive guide to CIM and CGMES with SPARQL and SHACL',
  lang: 'en',
  base: '/cimnemom/',
  outDir: root('dist/book'),
  cacheDir: root('node_modules/.cache/vitepress'),
  themeConfig: {
    siteTitle: 'CIM/CGMES Guide',
    search: { provider: 'local' },
    sidebar: [{ text: 'First steps', items: [
      { text: 'Find the breakers', link: '/find-the-breakers' },
      { text: 'Check the breakers', link: '/validate-the-breakers' },
    ] }],
    socialLinks: [{ icon: 'github', link: 'https://github.com/arne-bdt/cimnemom' }],
  },
  vue: { template: { compilerOptions: { isCustomElement: (tag) => tag === 'cim-example' } } },
  vite: { worker: { format: 'es' } },
}
