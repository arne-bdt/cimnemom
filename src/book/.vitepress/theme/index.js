import DefaultTheme from 'vitepress/theme'
import HammarvattnetDiagram from './HammarvattnetDiagram.vue'
import StorforsDiagram from './StorforsDiagram.vue'
import SvedalaMap from './SvedalaMap.vue'
import './diagram.css'
import './example.css'

export default {
  extends: DefaultTheme,
  enhanceApp({ app }) {
    for (const [name, diagram] of Object.entries({ HammarvattnetDiagram, StorforsDiagram, SvedalaMap })) app.component(name, diagram)
    // The build makes the pages without a browser. Custom elements exist only in a browser.
    if (!import.meta.env.SSR) import('../../lib/component.js')
  },
}
