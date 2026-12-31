import DefaultTheme from 'vitepress/theme'
import { textsOf } from '../../lib/texts/index.js'
import BusFinder from './graphics/BusFinder.vue'
import DownhillLine from './graphics/DownhillLine.vue'
import PlugsAndSockets from './graphics/PlugsAndSockets.vue'
import ProfileSheets from './graphics/ProfileSheets.vue'
import SwitchPositions from './graphics/SwitchPositions.vue'
import HammarvattnetDiagram from './HammarvattnetDiagram.vue'
import Layout from './Layout.vue'
import SvedalaMap from './SvedalaMap.vue'
import TermTable from './TermTable.vue'
import './diagram.css'
import './example.css'
import './graphics.css'
import './language.css'

export default {
  extends: DefaultTheme,
  Layout,
  enhanceApp({ app, router }) {
    const components = { BusFinder, DownhillLine, HammarvattnetDiagram, PlugsAndSockets, ProfileSheets, SvedalaMap, SwitchPositions, TermTable }
    for (const [name, component] of Object.entries(components)) app.component(name, component)
    // See theme-texts.js.
    app.config.globalProperties.$label = (key) => textsOf(router.route.data.relativePath.split('/')[0]).page[key]
    // The build makes the pages without a browser. Custom elements exist only in a browser.
    if (!import.meta.env.SSR) import('../../lib/component.js')
  },
}
