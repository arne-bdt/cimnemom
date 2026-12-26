import { afterEach, describe, expect, it, vi } from 'vitest'
import * as calculations from '../../src/ui/lib/calculations.js'

const module = { name: 'a', available: true, parameters: [
  { name: 'limits', title: 'Reactive limits', group: 'Control', type: 'BOOLEAN', initial: 'true', values: null, advanced: false },
  { name: 'steps', title: 'Iterations', group: 'Solver', type: 'INTEGER', initial: '15', values: null, advanced: true },
  { name: 'part', title: 'Part', group: 'Control', type: 'TEXT', initial: 'MAIN_PART', values: ['MAIN_PART', 'ALL'], advanced: false }] }
afterEach(() => vi.unstubAllGlobals())

// [utest->dsn~ui-calculation~1]
describe('the calculations', () => {
  it('use an available module', () => {
    const absent = { name: 'b', available: false }
    expect(calculations.chosenModule([absent, module], { module: 'b' })).toBe(module)
    expect(calculations.chosenModule([module, { ...module, name: 'c' }], { module: 'c' }).name).toBe('c')
    expect(calculations.chosenModule([absent], {})).toBeNull()
  })
  it('keep only the changed parameters', () => {
    const setting = { module: 'a', parameters: { a: { steps: '20', old: 'x' }, b: { y: '1' } } }
    const values = calculations.valuesOf(module, setting)
    expect(values).toEqual({ limits: 'true', steps: '20', part: 'MAIN_PART' })
    expect(calculations.changedValues(module, values)).toEqual({ steps: '20' })
    expect(calculations.withValues(setting, module, { ...values, steps: '15' })).toEqual({ module: 'a', parameters: { a: {}, b: { y: '1' } } })
  })
  it('find parameters and problems', () => {
    expect(calculations.groupsOf(module.parameters).map(([name, items]) => [name, items.length])).toEqual([['Control', 2], ['Solver', 1]])
    expect(calculations.groupsOf(module.parameters, 'solver iter').map(([name]) => name)).toEqual(['Solver'])
    const problem = (type, value, values) => calculations.problemOfValue({ type, initial: '1', values }, value) !== ''
    expect([problem('INTEGER', '1.5'), problem('INTEGER', ''), problem('NUMBER', '1e-4'), problem('NUMBER', 'x'), problem('LIST', 'BE,XX', ['BE']), problem('LIST', '', ['BE'])]).toEqual([true, true, false, true, true, false])
    expect(['MAIN_CONNECTED', 'NONE', 'BE', 'ControlArea'].map(calculations.valueText)).toEqual(['Main connected', 'None', 'BE', 'ControlArea'])
  })
  it('tell each status until the end', async () => {
    const answers = [{ id: '1', status: 'CALCULATING' }, { id: '1', status: 'DONE', result: { milliseconds: { load: 1234 } } }]
    vi.stubGlobal('fetch', vi.fn(async () => new Response(JSON.stringify(answers.shift()))))
    const told = []
    const last = await calculations.follow('/d', { id: '1', status: 'WAITING' }, (state) => told.push(calculations.statusText(state)))
    expect(told).toEqual(['calculates', 'complete'])
    expect(fetch.mock.calls.map(([path]) => path)).toEqual(['/d/calculations/1?after=WAITING', '/d/calculations/1?after=CALCULATING'])
    expect(calculations.stepsOf(last)).toEqual([['Read the grid', '1.23 s']])
  })
  it('send the selected data', async () => {
    vi.stubGlobal('fetch', vi.fn(async () => new Response('{}')))
    await calculations.startCalculation('/d', { at: 'branch=work', mas: ['http://x'], scenarioTime: '2026-01-01T00:30:00Z' }, [], { module: 'a', parameters: { steps: '3' }, authority: '', incomplete: false })
    const [path, { body }] = fetch.mock.calls[0]
    expect(path).toBe('/d/calculations?branch=work&mas=http%3A%2F%2Fx&scenarioTime=2026-01-01T00%3A30%3A00Z')
    expect(JSON.parse(body)).toEqual({ module: 'a', parameters: { steps: '3' }, incomplete: false })
    expect([calculations.targetOf({ from: 'main' }), calculations.targetOf({ from: '01234567-89ab-7def-8123-456789abcdef' })]).toEqual(['main', null])
  })
})
