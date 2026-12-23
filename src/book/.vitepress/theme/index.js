import DefaultTheme from 'vitepress/theme'
import './example.css'

export default {
  extends: DefaultTheme,
  enhanceApp() {
    // The build makes the pages without a browser. Custom elements exist only in a browser.
    if (!import.meta.env.SSR) import('../../lib/component.js')
  },
}
