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
    sidebar: [
      { text: 'First steps', items: [
        { text: 'Find the breakers', link: '/find-the-breakers' },
        { text: 'Check the breakers', link: '/validate-the-breakers' },
      ] },
      { text: 'The language of CIM', items: [
        { text: 'Everything is a triple', link: '/what-is-rdf' },
        { text: 'Identity', link: '/identity' },
        { text: 'Classes and inheritance', link: '/classes' },
      ] },
      { text: 'Inside a grid model', items: [
        { text: 'Profiles', link: '/profiles' },
        { text: 'The model header', link: '/model-header' },
        { text: 'Switch positions', link: '/switch-state' },
        { text: 'Topology', link: '/topology' },
        { text: 'Numbers, units and limits', link: '/numbers' },
      ] },
      { text: 'Exchange models', items: [
        { text: 'Assemble several grids', link: '/assembly' },
        { text: 'Difference models', link: '/differences' },
        { text: 'Two people, one grid', link: '/parallel-plans' },
        { text: 'What does "valid" mean?', link: '/validity' },
      ] },
      { text: 'Reference', items: [
        { text: 'SPARQL cookbook', link: '/cookbook' },
        { text: 'Bring your own grid', link: '/own-data' },
      ] },
    ],
    socialLinks: [{ icon: 'github', link: 'https://github.com/arne-bdt/cimnemom' }],
  },
  vue: { template: { compilerOptions: { isCustomElement: (tag) => tag === 'cim-example' } } },
  vite: { worker: { format: 'es' } },
}
