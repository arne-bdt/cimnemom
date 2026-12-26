import { afterEach, describe, expect, it, vi } from 'vitest'
import { AUTOMATIC, readSettings, saveDefault, saveSetting, settingOf, toggled, withOwn, withValue } from '../../src/ui/lib/settings.js'

const newStorage = () => {
  const values = new Map()
  return { getItem: (key) => values.get(key) ?? null, setItem: (key, value) => values.set(key, value) }
}
const list = (canChange = true) => [{ name: 'appearance', value: 'light', defaultValue: 'light', canChange, isOwn: false }, { name: AUTOMATIC, value: [], defaultValue: [], canChange, isOwn: false }]
const answer = (content) => vi.fn(async () => new Response(JSON.stringify(content)))
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-settings~2]
describe('the settings', () => {
  it('stay in the browser if there is no login', async () => {
    const storage = newStorage()
    vi.stubGlobal('fetch', answer(list()))
    await saveSetting(false, 'appearance', 'dark', storage)
    await saveSetting(false, AUTOMATIC, ['map'], storage)
    expect(fetch).not.toHaveBeenCalled()
    expect((await readSettings(false, storage)).map(({ value, isOwn }) => [value, isOwn])).toEqual([['dark', true], [['map'], true]])
    await saveSetting(false, 'appearance', undefined, storage)
    expect(settingOf(await readSettings(false, storage), 'appearance')).toMatchObject({ value: 'light', isOwn: false })
    // The default of an administrator applies to all users.
    expect(withOwn(list(false), storage)).toEqual(list(false))
  })
  it('are in the service if there is a login', async () => {
    const storage = newStorage()
    vi.stubGlobal('fetch', answer(list()))
    await saveSetting(true, AUTOMATIC, ['map'], storage)
    await saveSetting(true, AUTOMATIC, undefined, storage)
    await saveDefault('appearance', 'dark', false)
    expect(fetch.mock.calls.map(([path, { method, body }]) => [path, method, body])).toEqual([[`/settings/${AUTOMATIC}`, 'PUT', '["map"]'], [`/settings/${AUTOMATIC}`, 'DELETE', undefined],
      ['/settings/appearance/default', 'PUT', '{"value":"dark","canChange":false}']])
    expect(await readSettings(true, storage)).toEqual(list())
  })
  it('ignore incorrect content of the browser', async () => {
    for (const text of ['{', '[]', '1', '{"appearance":[],"automatic-reload":"map"}']) expect(withOwn(list(), { getItem: () => text })).toEqual(list())
    expect(withOwn(list(), null)).toEqual(list())
    await expect(saveSetting(false, 'appearance', 'dark', null)).resolves.toBeNull()
  })
  it('show a change immediately', () => {
    const changed = withValue(list(), 'appearance', 'dark')
    expect(changed[0]).toMatchObject({ value: 'dark', isOwn: true })
    expect(withValue(changed, 'appearance', undefined)).toEqual(list())
    expect(settingOf(null, AUTOMATIC)).toMatchObject({ value: [], canChange: false })
    expect(toggled(toggled(['a'], 'b', true), 'a', false)).toEqual(['b'])
  })
})
