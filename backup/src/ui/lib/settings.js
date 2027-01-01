import { change, read } from './api.js'

/** The settings of the user. With a login, the service keeps them. Without a login, it does not know the user, and the browser keeps them. */

const KEY = 'cimnemom.settings'
export const APPEARANCE = 'appearance'
export const AUTOMATIC = 'automatic-reload'
/** "readable" or "cim" */
export const NAMES = 'names'
/** The columns that the user selected, for each type */
export const COLUMNS = 'columns'
/** The base power in MVA for values in per unit, or 0 to hide them */
export const BASE_POWER = 'base-power'
/** The module for calculations, and the changed parameters of each module */
export const CALCULATION = 'calculation'
/** The groups of the menu that stay open */
export const MENU_GROUPS = 'menu'
const INITIAL = { [APPEARANCE]: 'system', [AUTOMATIC]: [], [NAMES]: 'readable', [COLUMNS]: {}, [BASE_POWER]: 100, [CALCULATION]: {}, [MENU_GROUPS]: [] }

function readOwn(storage) {
  try {
    const own = JSON.parse(storage.getItem(KEY))
    return own && typeof own === 'object' && !Array.isArray(own) ? own : {}
  } catch { return {} }
}
const isSameType = (one, other) => typeof one === typeof other && Array.isArray(one) === Array.isArray(other)

// [impl->dsn~ui-settings~3]
/** Put the values of the browser over the defaults of the service. */
export function withOwn(settings, storage) {
  const own = readOwn(storage)
  return settings.map((item) => item.canChange && Object.hasOwn(own, item.name) && isSameType(own[item.name], item.defaultValue) ? { ...item, value: own[item.name], isOwn: true } : item)
}
/** The setting, or its initial value while the page does not know the settings. */
export const settingOf = (settings, name) => settings?.find((item) => item.name === name) ?? { name, value: INITIAL[name], defaultValue: INITIAL[name], canChange: false, isOwn: false }

export async function readSettings(hasLogin, storage) {
  const settings = await read('/settings')
  return hasLogin ? settings : withOwn(settings, storage)
}

/** The list after a change of the user. The page shows it before the service answers. The value undefined means the default. */
export const withValue = (settings, name, value) => settings.map((item) => item.name !== name ? item
  : value === undefined ? { ...item, value: item.defaultValue, isOwn: false } : { ...item, value, isOwn: true })

const path = (name) => `/settings/${name}`
export async function saveSetting(hasLogin, name, value, storage) {
  if (hasLogin) return change(path(name), value === undefined ? { method: 'DELETE' } : { method: 'PUT', type: 'application/json', body: JSON.stringify(value) })
  const { [name]: old, ...others } = readOwn(storage)
  try { storage.setItem(KEY, JSON.stringify(value === undefined ? others : { ...others, [name]: value })) } catch { /* The choice applies until the page loads again. */ }
  return null
}
export const saveDefault = (name, value, canChange) => change(`${path(name)}/default`, { method: 'PUT', type: 'application/json', body: JSON.stringify({ value, canChange }) })

/** Add a text to a list, or remove it. */
export const toggled = (list, item, isIncluded) => [...list.filter((other) => other !== item), ...isIncluded ? [item] : []]
