import DefaultTheme from 'vitepress/theme'
import GridDiagram from './GridDiagram.vue'
import './example.css'

export default {
  extends: DefaultTheme,
  enhanceApp({ app }) {
    app.component('GridDiagram', GridDiagram)
    // The build makes the pages without a browser. Custom elements exist only in a browser.
    if (!import.meta.env.SSR) import('../../lib/component.js')
  },
}
