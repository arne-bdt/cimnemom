const KEY = 'cim-endpoint'
const listeners = new Set()

/** Return the address, or throw an error with a text for the reader. */
export function checkAddress(text) {
  let url
  try {
    url = new URL(text.trim())
  } catch {
    throw new Error('Enter a full address, for example http://localhost:3030/ds/sparql.')
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') throw new Error('The address must start with http:// or https://.')
  if (url.username || url.password) throw new Error('The address must not contain a user name or a password. The book does not use them.')
  url.hash = ''
  return url.href
}

/** One setting for all examples. The browser keeps it until the reader closes the tab. */
// [impl->dsn~book-endpoint-setting~1]
export const endpointSetting = {
  get: () => sessionStorage.getItem(KEY),
  set(text) {
    sessionStorage.setItem(KEY, checkAddress(text))
    listeners.forEach((listener) => listener())
  },
  clear() {
    sessionStorage.removeItem(KEY)
    listeners.forEach((listener) => listener())
  },
  /** Call the listener after each change. Return a function that stops this. */
  onChange(listener) {
    listeners.add(listener)
    return () => listeners.delete(listener)
  },
}
