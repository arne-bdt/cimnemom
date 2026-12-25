import { describe, expect, it } from 'vitest'
import { readAppearance, themeOf, writeAppearance } from '../../src/ui/lib/theme.js'

// [utest->dsn~ui-appearance~2]
describe('the appearance', () => {
  it('follows the computer until the user selects one', () => {
    const values = new Map()
    const storage = { getItem: (key) => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) }
    expect(readAppearance(storage)).toBe('system')
    writeAppearance(storage, 'dark')
    expect(readAppearance(storage)).toBe('dark')
    writeAppearance(storage, 'toString')
    expect(readAppearance(storage)).toBe('system')
    expect([['system', true], ['system', false], ['light', true], ['dark', false]].map(([value, isDark]) => themeOf(value, isDark))).toEqual(['g100', 'white', 'white', 'g100'])
  })
  it('also works if the browser has no storage', () => {
    expect(readAppearance(null)).toBe('system')
    expect(() => writeAppearance(null, 'dark')).not.toThrow()
  })
})
