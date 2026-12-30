import { fileURLToPath } from 'node:url'

/** VitePress has no setting for these English texts. `$label` gives the text in the language of the page. */
export const FIXED_TEXTS = {
  'VPNavBarExtra.vue': ['label="extra navigation"', ':label="$label(\'extraNavigation\')"'],
  'VPNavBarHamburger.vue': ['aria-label="mobile navigation"', ':aria-label="$label(\'mobileNavigation\')"'],
  'VPDocFooter.vue': ['>Pager<', '>{{ $label(\'pager\') }}<'],
  'VPSidebar.vue': ['Sidebar Navigation', '{{ $label(\'sidebarNavigation\') }}'],
  'VPSidebarItem.vue': ['aria-label="toggle section"', ':aria-label="$label(\'toggleSection\')"'],
}

/** Replace the texts in the source of the VitePress theme. An update of VitePress that changes one of them stops the build. */
// [impl->dsn~book-texts~1]
export const themeTexts = {
  name: 'book-theme-texts',
  enforce: 'pre',
  transform(code, id) {
    const [, name] = /\/theme-default\/components\/(\w+\.vue)$/.exec(id) ?? []
    if (!Object.hasOwn(FIXED_TEXTS, name ?? '')) return
    const [from, to] = FIXED_TEXTS[name]
    if (!code.includes(from)) this.error(`${name} does not contain ${from}. Adapt theme-texts.js to the new version of VitePress.`)
    return { code: code.replace(from, () => to), map: null }
  },
}

/** The language menu of the theme uses this file and not its own one. */
export const themeAlias = [{ find: /^.*\/composables\/langs(\.js)?$/, replacement: fileURLToPath(new URL('theme/langs.js', import.meta.url)) }]
