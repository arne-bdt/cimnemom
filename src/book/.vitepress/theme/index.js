import DefaultTheme from 'vitepress/theme'
import { textsOf } from '../../lib/texts/index.js'
import HammarvattnetDiagram from './HammarvattnetDiagram.vue'
import Layout from './Layout.vue'
import StorforsDiagram from './StorforsDiagram.vue'
import SvedalaMap from './SvedalaMap.vue'
import TermTable from './TermTable.vue'
import './diagram.css'
import './example.css'
import './language.css'

export default {
  extends: DefaultTheme,
  Layout,
  enhanceApp({ app, router }) {
    for (const [name, component] of Object.entries({ HammarvattnetDiagram, StorforsDiagram, SvedalaMap, TermTable })) app.component(name, component)
    // See theme-texts.js.
    app.config.globalProperties.$label = (key) => textsOf(router.route.data.relativePath.split('/')[0]).page[key]
    // The build makes the pages without a browser. Custom elements exist only in a browser.
    if (!import.meta.env.SSR) import('../../lib/component.js')
  },
}
