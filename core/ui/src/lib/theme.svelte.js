/** The light and the dark appearance. Without a selection, the setting of the computer applies. */

const KEY = 'cimnemom.appearance'
const isSystemDark = matchMedia('(prefers-color-scheme: dark)')
/** A browser can prohibit the storage. Then the selection applies until the page loads again. */
const storage = (() => { try { return localStorage } catch { return null } })()

export const theme = $state({ isDark: false })

function show() {
  const own = storage?.getItem(KEY)
  theme.isDark = own ? own === 'dark' : isSystemDark.matches
  document.documentElement.setAttribute('theme', theme.isDark ? 'g100' : 'white')
}

export function startTheme() {
  isSystemDark.addEventListener('change', show)
  show()
}

export function changeTheme() {
  const next = theme.isDark ? 'light' : 'dark'
  // The same appearance as the computer needs no own selection. The page then follows the computer again.
  if ((next === 'dark') === isSystemDark.matches) storage?.removeItem(KEY)
  else storage?.setItem(KEY, next)
  show()
}
