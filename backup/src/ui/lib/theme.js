/** The light and the dark appearance. The browser keeps a copy of the setting, because the page needs it before the first answer of the service. */

const KEY = 'cimnemom.appearance'
export const APPEARANCES = { system: 'as the computer', light: 'light', dark: 'dark' }

// [impl->dsn~ui-appearance~2]
/** The name of the Carbon theme. Without a selection, the setting of the computer applies. */
export const themeOf = (appearance, isSystemDark) => (appearance === 'dark' || (appearance !== 'light' && isSystemDark) ? 'g100' : 'white')

/** A browser can prohibit the storage. Then the selection applies until the page loads again. */
export function readAppearance(storage) {
  try {
    const value = storage.getItem(KEY)
    return Object.hasOwn(APPEARANCES, value ?? '') ? value : 'system'
  } catch { return 'system' }
}
export function writeAppearance(storage, value) {
  try { storage.setItem(KEY, value) } catch { /* The page also works without the storage. */ }
}
