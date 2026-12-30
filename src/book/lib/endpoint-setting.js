import { bookError } from './example.js'

const KEY = 'cim-endpoint'
const listeners = new Set()

/** Return the address, or throw an error with a text for the reader. */
export function checkAddress(text) {
  let url
  try {
    url = new URL(text.trim())
  } catch {
    throw bookError('address', 'fullAddress')
  }
  if (url.protocol !== 'http:' && url.protocol !== 'https:') throw bookError('address', 'addressStart')
  if (url.username || url.password) throw bookError('address', 'addressPassword')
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
