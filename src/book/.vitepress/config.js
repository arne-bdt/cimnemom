import { fileURLToPath } from 'node:url'

const root = (path) => fileURLToPath(new URL(`../../../${path}`, import.meta.url))

export default {
  title: 'Semantic Guide for CIM/CGMES',
  description: 'An interactive guide to CIM and CGMES with SPARQL and SHACL',
  lang: 'en',
  base: '/cimnemom/',
  head: [['link', { rel: 'icon', type: 'image/svg+xml', href: '/cimnemom/icon.svg' }]],
  outDir: root('dist/book'),
  cacheDir: root('node_modules/.cache/vitepress'),
  themeConfig: {
    logo: { src: '/logo.svg', alt: '' },
    siteTitle: 'CIM/CGMES Guide',
    search: { provider: 'local' },
    // [impl->dsn~book-reading-order~1]
    sidebar: [
      { text: 'Introduction', items: [
        { text: 'Why CIM exists', link: '/why-cim' },
        { text: 'Meet Svedala', link: '/meet-svedala' },
        { text: 'Objects and classes', link: '/objects' },
        { text: 'Terminals and nodes', link: '/terminals' },
        { text: 'From one grid to the whole', link: '/exchange' },
      ] },
      { text: 'Ask questions', items: [
        { text: 'Everything is a triple', link: '/what-is-rdf' },
        { text: 'Find the breakers', link: '/find-the-breakers' },
        { text: 'Count and add', link: '/count-and-add' },
        { text: 'Identity', link: '/identity' },
        { text: 'Classes and inheritance', link: '/classes' },
        { text: 'The dictionary', link: '/dictionary' },
      ] },
      { text: 'Inside a grid model', items: [
        { text: 'Profiles', link: '/profiles' },
        { text: 'The model header', link: '/model-header' },
        { text: 'Switch positions', link: '/switch-state' },
        { text: 'Topology', link: '/topology' },
        { text: 'Numbers, units and limits', link: '/numbers' },
        { text: 'Transformers and voltage', link: '/transformers' },
        { text: 'Generators and their voltage', link: '/generators' },
        { text: 'Power flow results', link: '/power-flow' },
      ] },
      { text: 'Exchange models', items: [
        { text: 'Boundaries', link: '/boundaries' },
        { text: 'Assemble several grids', link: '/assembly' },
        { text: 'Difference models', link: '/differences' },
        { text: 'Two people, one grid', link: '/parallel-plans' },
      ] },
      { text: 'Check the rules', items: [
        { text: 'Check the breakers', link: '/validate-the-breakers' },
        { text: 'What does "valid" mean?', link: '/validity' },
      ] },
      { text: 'Reference', items: [
        { text: 'SPARQL cookbook', link: '/cookbook' },
        { text: 'Bring your own grid', link: '/own-data' },
        { text: 'Work with cimnemom', link: '/work-with-cimnemom' },
        { text: 'Abbreviations', link: '/abbreviations' },
        { text: 'What this book does not cover', link: '/not-covered' },
        { text: 'About the data', link: '/about-the-data' },
      ] },
    ],
    socialLinks: [{ icon: 'github', link: 'https://github.com/arne-bdt/cimnemom' }],
  },
  vue: { template: { compilerOptions: { isCustomElement: (tag) => tag === 'cim-example' } } },
  vite: { worker: { format: 'es' } },
}
