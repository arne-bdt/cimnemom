// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { setLimits } from '../../../src/ui/lib/limits.js'
import Results from '../../../src/ui/pages/Results.svelte'
import GridState from '../../../src/ui/parts/GridState.svelte'
import { close, gate, json, press, serve, show } from './page.svelte.js'

/** The values of each time come from the test. The queries have their own tests, and the browser tests use real results. */
const mock = vi.hoisted(() => ({ answer: null, drawing: null, names: null, graphs: null, models: null }))
vi.mock('../../../src/ui/lib/gridstate.js', async (original) => ({ ...await original(), makeReader: (data, selection, signal, open) => async (time) => { await open(data, { ...selection, scenarioTime: time }, signal); return { time, ...await mock.answer(time) } } }))
vi.mock('../../../src/ui/lib/griddrawing.js', async (original) => ({ ...await original(), findDrawing: async (...parameters) => mock.drawing(...parameters), hasDiagram: ({ graphs }) => graphs.includes('diagrams') }))
vi.mock('../../../src/ui/lib/view.js', async (original) => ({ ...await original(), openContext: async (data, { scenarioTime }) => ({ scenarioTime, graphs: mock.graphs(scenarioTime), report: { models: mock.models(scenarioTime) } }), readNames: async (context, objects) => mock.names(context, objects) }))

const LIMITED = ['line', 'trafo', 'level']
const found = (line, { trafo = 20, voltage = 400, ...change } = {}) => ({ problem: '', loadings: [['line', line], ['trafo', trafo]].flatMap(([object, percent]) => percent === null ? [] : [{ object, percent, value: percent * 10, limit: 1000, unit: 'A' }]), voltages: [{ object: 'level', nominal: 380, low: 370, high: 410, lowest: voltage, highest: voltage }],
  losses: line / 10, withoutFlow: 0, hasFlows: true, leftOut: [], limited: new Set(LIMITED), limitedLevels: new Set(['level']), notCompared: new Map(), atBorder: 0, isPartial: false, hasEquipment: true, missing: [], sources: ['http://north.example'], ...change })
const NONE = { problem: 'There are no results of a power flow (SV).' }
const from = (start, count, minutes) => Array.from({ length: count }, (_, i) => new Date(Date.parse(start) + i * minutes * 60e3).toISOString().replace('.000', ''))

const session = { login: false, user: null, rights: ['READ', 'EDIT'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: null }
const dataOf = (times) => ({ dataset: 'grid', base: '/grid', commit: 'c1', session, entries: times.map((scenarioTime) => ({ kind: 'grid', data: { profile: 'SSH', mas: 'http://north.example', scenarioTime } })), refs: [{ type: 'branch', name: 'main' }], schema: async () => new Map() })
beforeEach(() => {
  localStorage.clear(); access.setSession(session); serve(() => undefined); setLimits({})
  mock.drawing = async () => null
  mock.graphs = () => ['diagrams']
  mock.models = () => []
  mock.names = (_, objects) => new Map(objects.map((object) => [object, { name: `The ${object}`, type: 'http://iec.ch/TC57/CIM100#ACLineSegment' }]))
})
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null); setLimits({ maxColumns: 100, maxValues: 5_000_000 }) })

const text = (selector = 'body') => document.querySelector(selector)?.textContent.replace(/\s+/g, ' ').trim() ?? ''
const all = (selector) => [...document.querySelectorAll(selector)]
const cellsOf = (object) => all(`[data-object="${object}"] [role=gridcell]`)
/** Show the state for some times. The address is the one of the test, and each choice changes it. */
async function open(times, answer, more = '', props = {}) {
  mock.answer = async (time) => answer(times.indexOf(time), time)
  const data = dataOf(times)
  const page = show(GridState, { search: `?dataset=grid&view=results${more}`, data, place: {}, times, onplace: null, ...props })
  const place = { ...page.props.selection }
  const onplace = vi.fn((change) => { Object.assign(place, change); page.change({ place: { ...place } }) })
  page.change({ place: { ...place }, onplace })
  await vi.waitFor(() => { if (document.querySelector('progress') || text('.progress')) throw new Error('The page reads.') }, { timeout: 5000 })
  flushSync()
  return { ...page, onplace, place }
}
const click = (element) => { element.dispatchEvent(new MouseEvent('click', { bubbles: true })); flushSync() }
const key = async (name) => { document.activeElement.dispatchEvent(new KeyboardEvent('keydown', { key: name, bubbles: true })); await Promise.resolve(); flushSync(); await Promise.resolve() }

// [utest->dsn~ui-results-layout~1]
describe('a day in quarter hours', () => {
  const day = from('2030-01-14T23:00:00Z', 96, 15)
  const answer = (i) => found(i === 70 ? 112 : i > 64 && i < 80 ? 90 : 50, { voltage: i === 10 ? 420 : 400 })
  it('first tells the state in words and figures', async () => {
    await open(day, answer)
    expect(text('.results-head [role=status]')).toBe('✖ Limits violated for 0.5 of 24 h')
    await vi.waitFor(() => expect(all('.results-figures button').map((item) => item.textContent)).toEqual([expect.stringMatching(/^112\.0 %highest loading: The line, /), '1objects above their limit', '1of 1 voltage level outside their limits', expect.stringMatching(/^11\.2 MWhighest losses, /)]))
    expect(text('.results-gaps')).toBe('Source: SV of north.example')
  })
  it('has one column for each hour, and a click opens the quarter hours of a cell', async () => {
    const { onplace } = await open(day, answer)
    expect(cellsOf('line')).toHaveLength(24)
    expect(cellsOf('line').filter((cell) => cell.classList.contains('over')).map((cell) => cell.textContent)).toEqual(['112'])
    click(cellsOf('line')[17])
    expect(onplace).toHaveBeenLastCalledWith({ chosen: 'line', time: day[70] })
    expect(all('.open-hour button').map((item) => item.querySelector('strong').textContent)).toEqual(['90.0', '90.0', '112.0', '90.0'])
    expect(all('.open-hour button').map((item) => item.getAttribute('aria-pressed'))).toEqual(['false', 'false', 'true', 'false'])
    expect(text('.open-hour')).toContain('✖ limit violated')
    // Only one cell is open.
    click(cellsOf('level')[2])
    expect(all('.open-hour')).toHaveLength(1)
    expect(text('.open-hour')).toContain('voltage too high')
    click(cellsOf('level')[2])
    expect(all('.open-hour')).toHaveLength(0)
  })
  it('shows each quarter hour as a bar, and a violation has its own sign', async () => {
    await open(day, answer, '&mode=times')
    expect(cellsOf('line')).toHaveLength(96)
    expect(document.querySelector('.over-time table').classList.contains('small')).toBe(true)
    expect(cellsOf('line')[70].className).toMatch(/over/)
  })
  it('selects a time from the curve, a figure and the buttons', async () => {
    const { place } = await open(day, answer)
    expect(text('.selected-values h2')).toContain('worst time')
    await press('◀Time before')
    expect(place.time).toBe(day[69])
    expect(text('.selected-values h2')).toContain('selected time')
    click(all('.results-figures button')[0])
    expect(place).toMatchObject({ time: day[70], chosen: 'line' })
  })
  it('works with the keyboard, and has one stop for the key Tab', async () => {
    const { place } = await open(day, answer)
    expect(all('.over-time [tabindex="0"]')).toHaveLength(1)
    document.querySelector('.over-time [tabindex="0"]').focus()
    await key('Home')
    expect(document.activeElement.getAttribute('aria-label')).toMatch(/^The line, 2030-01-1[45], .*: 50\.0 %, good, worst at/)
    for (let i = 0; i < 17; i++) await key('ArrowRight')
    await key('Enter')
    expect(place).toMatchObject({ chosen: 'line', time: day[70] })
    expect(all('.open-hour')).toHaveLength(1)
    await key('Escape')
    await vi.waitFor(() => expect(all('.open-hour')).toHaveLength(0))
    await key('ArrowDown')
    expect(document.activeElement.closest('[data-object]').dataset.object).toBe('level')
    await key('End')
    expect(document.activeElement.dataset.c).toBe('23')
    expect(all('.over-time [tabindex="0"]')).toHaveLength(1)
  })
  it('sorts the rows, and filters them', async () => {
    const { place } = await open(day, answer)
    expect(all('[data-object]').map((row) => row.dataset.object)).toEqual(['line', 'level'])
    const buttons = all('[aria-label="Objects in the table"] button')
    expect(buttons.map((item) => item.textContent.trim())).toEqual(['✖ 2 with a violated limit', '0 near the limit', '0 not compared', '3 in all'])
    expect(buttons.map((item) => item.disabled)).toEqual([false, true, true, false])
    click(buttons[3])
    expect(place.state).toBe('all')
    expect(all('[data-object]').map((row) => row.dataset.object)).toEqual(['line', 'trafo', 'level'])
    click(all('.over-time .sort')[1])
    expect(place.sort).toBe('duration')
  })
  it('has a link to each object at the selected time', async () => {
    await open(day, answer)
    const link = new URL(document.querySelector('[data-object=line] a').getAttribute('href'), 'http://a')
    expect(Object.fromEntries(link.searchParams)).toMatchObject({ view: 'object', object: 'line', scenarioTime: day[70] })
  })
})

// [utest->dsn~ui-results-layout~1]
describe('other times', () => {
  it('a day with 25 hours has 25 columns, and tells the equal hours apart', async () => {
    const times = from('2030-10-26T22:00:00Z', 100, 15)
    await open(times, () => found(50))
    const clocks = all('.over-time thead th[data-c]').map((item) => item.textContent)
    // The zone of the computer decides, thus the test also operates in UTC.
    const isBrussels = Intl.DateTimeFormat().resolvedOptions().timeZone === 'Europe/Brussels'
    expect(clocks).toHaveLength(25)
    if (isBrussels) expect(new Set(clocks).size).toBe(25)
    expect(text('.results-head [role=status]')).toBe('✔ No violated limit')
  })
  it('times with gaps have a column each, and no number for hours that do not exist', async () => {
    const times = ['00:00', '01:00', '02:00', '06:00', '06:15', '06:30', '12:00', '18:00', '19:00'].map((clock) => `2030-01-15T${clock}:00Z`)
    await open(times, (i) => found(i === 4 ? 105 : 60))
    expect(cellsOf('line').map((cell) => cell.textContent)).toEqual(['60', '60', '60', '60', '105', '60', '60', '60', '60'])
    expect(all('.over-time thead tr:last-child .gap').length).toBeGreaterThan(0)
    expect(all('[aria-label="Columns of the table"] button').map((item) => [item.textContent, item.getAttribute('aria-pressed')])).toEqual([['Hours', 'false'], ['Each time', 'true']])
  })
  it('one time has no curve and no table of times', async () => {
    await open(['2030-01-15T18:00:00Z'], () => found(104, { voltage: 350 }))
    expect(text('.results-head [role=status]')).toBe('✖ Limits violated')
    expect(document.querySelector('.over-time')).toBeNull()
    expect(all('.time-step')).toHaveLength(0)
    await vi.waitFor(() => expect(all('.worst tbody tr').map((row) => row.textContent.replace(/\s+/g, ' '))).toEqual([expect.stringMatching(/The line.*104\.0.*limit violated/), expect.stringMatching(/The level.*▼94\.6.*voltage too low.*350\.0.*370/)]))
  })
  it('data without a time is one result', async () => {
    await open([''], () => found(50))
    expect(text('.selected-values h2')).toContain('Data without a time')
  })
})

// [utest->dsn~ui-results-layout~1]
describe('what the page does not know', () => {
  const day = from('2030-01-15T00:00:00Z', 4, 60)
  it('is in words, without a click', async () => {
    await open(day, (i) => i === 1 ? NONE : found(50, { withoutFlow: 7, notCompared: new Map([['trafo', false]]), isPartial: true }))
    expect(text('.results-gaps summary')).toContain('▲ 1 of 4 times without results · 1 of 3 objects not compared · 7 elements not in the losses · More data that you cannot read')
    expect(text('.results-head [role=status]')).toBe('▲ No violated limit found')
    expect(text('.results-gaps')).toContain('There are no results of a power flow (SV).')
    expect(text('.results-figures')).toContain('≥ 0')
    expect(all('[aria-label="Objects in the table"] button').map((item) => item.textContent.trim())).toContain('1 not compared')
  })
  // [utest->dsn~ui-missing-inputs~3]
  it('contains the inputs that the calculation did not have', async () => {
    const report = (isComplete) => ({ isComplete, scenarioTime: '2030-01-14T23:00:00Z', profiles: [], models: [], outdated: [], withoutValues: isComplete ? [] : [{ type: 'http://iec.ch/TC57/CIM100#EnergyConsumer', profile: 'SSH', count: 6, objects: [] }] })
    const times = from('2030-01-14T23:00:00Z', 2, 60)
    for (const [commit, last, state] of [['g1', false, '▲ No violated limit found'], ['g2', true, '✔ No violated limit']]) {
      serve((line) => line.includes('/study/missing') ? json(report(last || line.includes('T23%3A00'))) : undefined)
      const data = { ...dataOf(times), commit, session: { ...session, type: 'STUDY' } }
      await open(times, () => found(50), '', { data })
      await vi.waitFor(() => expect(text('.results-head [role=status]')).toBe(state))
      expect(text('.results-gaps').includes('Calculated without: values of 6 objects, at 1 of 2 times')).toBe(!last)
    }
  })
  it('makes no cell good', async () => {
    await open(day, (i) => i === 1 ? NONE : found(50, { notCompared: new Map([['trafo', false]]), trafo: null }), '&state=all')
    expect(cellsOf('line').map((cell) => cell.textContent)).toEqual(['50', '–', '50', '50'])
    expect(cellsOf('trafo').map((cell) => cell.textContent)).toEqual(['?', '–', '?', '?'])
  })
  it('a study without results has only the reason and the next step', async () => {
    await open(day, () => NONE)
    expect(text()).toContain('Times without usable results: 4 of 4.')
    expect(text()).toContain('This does not mean that all limits are satisfied.')
    expect(all('a').some((link) => /view=calculation/.test(link.getAttribute('href')) && link.textContent === 'Calculate a power flow')).toBe(true)
    expect([document.querySelector('.over-time'), document.querySelector('.results-figures'), document.querySelector('.results-band')]).toEqual([null, null, null])
  })
  it.each([[false], [true]])('tells that elements are not in the losses, with a report %s', async (hasReport) => {
    await open(['2030-01-15T18:00:00Z'], () => found(50, { withoutFlow: 7 }), '', { hasReport })
    expect(text('.gaps summary')).toContain('7 elements not in the losses')
    expect(text('.ranges')).toContain('Losses ≥ 5.0 MW')
    expect(Boolean(document.querySelector('h1'))).toBe(!hasReport)
  })
  it('an error of one time does not hide the others', async () => {
    await open(day, (i) => { if (i === 2) throw new Error('The store does not answer.'); return found(50) })
    expect(text('.results-gaps')).toContain('The store does not answer.')
    expect(cellsOf('line')).toHaveLength(4)
  })
})

// [utest->dsn~ui-results-layout~1]
describe('different times of the authorities', () => {
  const times = from('2030-01-15T00:00:00Z', 8, 15)
  const hourly = (i) => i % 4 ? found(40, { trafo: null, limited: new Set(['line', 'level']) }) : found(40, { sources: ['http://north.example', 'http://belgovia.bo/CGMES'] })
  it('are in words, and the page does not tell that all limits are satisfied', async () => {
    await open(times, hourly)
    expect(text('.results-head [role=status]')).toBe('▲ No violated limit found')
    expect(text('.results-gaps summary')).toContain('belgovia.bo/CGMES has no results at 6 of 8 times · 1 of 3 objects not compared')
    expect(text('.results-gaps details')).toMatch(/No results of belgovia\.bo\/CGMES: \S+ to/)
    expect(text('.results-figures')).toContain('≥ 40.0 %')
    expect(text('.results-figures')).toContain('≥ 4.0 MW')
    // The button has the same number as the warning, and the curve has a sign where the values are absent.
    expect(all('[aria-label="Objects in the table"] button').map((item) => item.textContent.trim())).toContain('1 not compared')
    expect(all('.loading-curve text').map((item) => item.textContent)).toEqual(['?', '?'])
    expect(document.querySelector('.loading-curve').getAttribute('aria-label')).toContain('At 6 times, the page did not compare all objects')
  })
  it('a click on the number of a time shows these objects', async () => {
    const { place } = await open(times, hourly, `&time=${times[1]}`)
    click(document.querySelector('.ranges button'))
    expect(place.state).toBe('unknown')
    expect(all('[data-object]').map((row) => row.dataset.object)).toEqual(['trafo'])
  })
  it('a time without the equipment has its own reason, and no advice to calculate', async () => {
    await open(times.slice(0, 2), (i) => i ? found(0, { loadings: [], voltages: [], limited: new Set(), limitedLevels: new Set(), losses: null, hasFlows: false, hasEquipment: false, missing: ['urn:uuid:eq'] }) : found(40))
    expect(text()).toContain('The equipment and its limits are not in the context of this time')
    expect(text()).toContain('urn:uuid:eq')
    expect(text()).not.toContain('contain no flows')
    expect(text('.results-head [role=status]')).toBe('▲ No violated limit found')
    expect(all('a').some((link) => /view=context/.test(link.getAttribute('href')) && link.textContent === 'Examine the context')).toBe(true)
  })
  it('a time without limits is in the warning', async () => {
    await open(times.slice(0, 4), (i) => i === 2 ? found(0, { loadings: [], voltages: [], limited: new Set(), limitedLevels: new Set() }) : found(40))
    expect(text('.results-head [role=status]')).toBe('▲ No violated limit found')
    expect(text('.results-gaps summary')).toContain('1 of 4 times without limits')
  })
})

// [utest->dsn~ui-results-table~1]
describe('the selected object', () => {
  const times = from('2030-01-15T00:00:00Z', 8, 15)
  it('has its periods in words', async () => {
    const { place } = await open(times, (i) => found(i === 2 || i === 3 ? 110 : 50))
    await vi.waitFor(() => expect(text('.object-story')).toMatch(/^The line: highest 110\.0 % at \d\d:30, limit violated \d\d:30 to \d\d:00$/))
    expect(document.querySelector('[data-object=line] .sum').title).toMatch(/, limit violated/)
    click(all('[aria-label="Objects in the table"] button')[3])
    click(cellsOf('trafo')[0])
    expect(place.chosen).toBe('trafo')
    await vi.waitFor(() => expect(text('.object-story')).toMatch(/^The trafo: highest 20\.0 % at \S+, no violated limit$/))
  })
  it('is in the table also if the selection of the rows does not contain it', async () => {
    await open(times, () => found(110), '&chosen=trafo')
    expect(all('[data-object]').map((row) => row.dataset.object)).toEqual(['trafo', 'line'])
  })
  it('a voltage level without a limit has no false limit in the list', async () => {
    await open(times.slice(0, 1), () => found(50, { voltages: [{ object: 'level', nominal: 380, lowest: 400, highest: 401 }], limited: new Set(['line', 'trafo']), limitedLevels: new Set() }), '&state=all')
    await vi.waitFor(() => expect(text('.worst tbody tr:last-child')).toMatch(/^The level.*no limit ?401\.0 ?kV$/))
    expect(text('.worst tbody tr:last-child')).not.toMatch(/105|380/)
  })
  it('has a name that the page reads one more time after an error, and a text if this also fails', async () => {
    let calls = 0
    mock.names = () => { calls++; throw new Error('No answer') }
    await open(times, () => found(110))
    await vi.waitFor(() => expect(text('[data-object=line] a')).toBe('name not read'))
    const failed = calls
    expect(failed % 2).toBe(0)
    await new Promise((next) => { setTimeout(next, 50) })
    expect(calls).toBe(failed)
  })
  it('each cell and each time has a text for a screen reader', async () => {
    await open(from('2030-01-15T00:00:00Z', 96, 15), (i) => i === 3 ? NONE : found(110), '&mode=times')
    expect(cellsOf('line').slice(1, 5).map((cell) => cell.getAttribute('aria-label'))).toEqual(['110.0 %, limit violated', '110.0 %, limit violated', 'no result', '110.0 %, limit violated'])
    expect(all('.over-time th[data-c]').every((head) => /^2030-01-1\d \d\d:\d\d$/.test(head.getAttribute('aria-label')))).toBe(true)
    expect(document.querySelector('[role=grid]').hasAttribute('aria-rowcount')).toBe(false)
  })
  it('with a key that the user holds, the address changes only at the end', async () => {
    const { onplace } = await open(times, () => found(110), `&time=${times[0]}`)
    const before = onplace.mock.calls.length
    const heading = document.querySelector('.selected-values h2')
    for (let i = 0; i < 5; i++) heading.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', repeat: true, bubbles: true }))
    flushSync()
    expect(text('.selected-values h2')).toMatch(/:15/)
    expect(onplace.mock.calls.length).toBe(before)
    await vi.waitFor(() => expect(onplace.mock.calls.slice(before)).toEqual([[{ time: times[5] }]]))
  })
})

// [utest->dsn~ui-results-layout~1]
describe('new data', () => {
  const times = from('2030-01-15T00:00:00Z', 8, 15)
  const base = { kind: 'calculated', graphs: [], id: '', title: 'Grid', others: [], places: { substations: [], endsOf: new Map(), stationsOf: () => [] }, items: [{ object: 'line', points: [[0, 0], [100, 0]] }] }
  const ready = () => vi.waitFor(() => { if (text('.progress')) throw new Error('The page reads.') }, { timeout: 5000 })
  it('keeps the open hour and the focus until the new values are there', async () => {
    const page = await open(times, () => found(110), '&mode=hours')
    click(cellsOf('line')[1])
    cellsOf('line')[1].focus()
    const wait = gate()
    mock.answer = async () => { await wait.wait; return found(120) }
    page.change({ data: { ...dataOf(times), commit: 'c2' } })
    expect(text('.results-head [role=status]')).toMatch(/Limits violated for 2 of 2 h New data: 0 of 8 times/)
    expect(all('.open-hour')).toHaveLength(1)
    expect(document.activeElement).toBe(cellsOf('line')[1])
    expect(cellsOf('line')[1].textContent).toBe('110')
    wait.open()
    await ready()
    expect(cellsOf('line')[1].textContent).toBe('120')
    expect(all('.open-hour')).toHaveLength(1)
    expect(document.activeElement).toBe(cellsOf('line')[1])
  })
  it('gives new names and a new drawing', async () => {
    const drawings = vi.fn(async () => base)
    mock.drawing = drawings
    const page = await open(times, () => found(110))
    await vi.waitFor(() => expect(text('[data-object=line] a')).toBe('The line'))
    await vi.waitFor(() => expect(document.querySelector('svg.small')).toBeTruthy())
    mock.names = (_, objects) => new Map(objects.map((object) => [object, { name: `New ${object}` }]))
    const before = drawings.mock.calls.length
    page.change({ data: { ...dataOf(times), commit: 'c2' } })
    await ready()
    await vi.waitFor(() => expect(text('[data-object=line] a')).toBe('New line'))
    await vi.waitFor(() => expect(drawings.mock.calls.length).toBeGreaterThan(before))
  })
  it('shows the drawing again after a time without results', async () => {
    mock.drawing = async () => base
    const page = await open(times, () => found(110))
    await vi.waitFor(() => expect(document.querySelector('svg.small')).toBeTruthy())
    mock.answer = async () => NONE
    page.change({ data: { ...dataOf(times), commit: 'c2' } })
    await ready()
    expect(text()).toContain('Times without usable results: 8 of 8.')
    mock.answer = async () => found(110)
    page.change({ data: { ...dataOf(times), commit: 'c3' } })
    await ready()
    await vi.waitFor(() => expect(document.querySelector('svg.small')).toBeTruthy())
  })
})

// [utest->dsn~ui-results-data~1]
describe('the sequence', () => {
  it('has no final number and no sign of an absent result while it reads', async () => {
    const times = from('2030-01-15T00:00:00Z', 8, 60)
    const last = gate()
    mock.answer = async (time) => { if (time !== times[0]) await last.wait; return found(time === times[5] ? 120 : 20) }
    show(GridState, { search: `?dataset=grid&view=results&scenarioTime=${times[0]}`, data: dataOf(times), place: {}, times, onplace: () => {} })
    await vi.waitFor(() => expect(text('.selected-values')).toContain('20.0'))
    expect(all('.results-figures strong').map((item) => item.textContent)).toEqual(['≥ 20.0 %', '≥ 0', '≥ 0', '≥ 2.0 MW'])
    expect(all('[aria-label="Objects in the table"] button').map((item) => [item.textContent.trim(), item.disabled])).toEqual([['… with a violated limit', false], ['… near the limit', false], ['… not compared', false], ['… in all', false]])
    expect(cellsOf('line').slice(1).map((cell) => [cell.textContent, cell.className.includes('pending')])).toEqual(Array(7).fill(['', true]))
    last.open()
    await vi.waitFor(() => expect(all('.results-figures strong').map((item) => item.textContent)).toEqual(['120.0 %', '1', '0', '12.0 MW']), { timeout: 3000 })
  })
  it('shows the selected time first, and keeps the rows until all times are there', async () => {
    const times = from('2030-01-15T00:00:00Z', 8, 60)
    const last = gate()
    const order = []
    mock.answer = async (time) => { const i = times.indexOf(time); order.push(i); if (i !== 5) await last.wait; return found(i === 5 ? 85 : 20, { trafo: i === 1 ? 130 : 30 }) }
    const data = dataOf(times)
    show(GridState, { search: `?dataset=grid&view=results&scenarioTime=${times[5]}`, data, place: {}, times, onplace: () => {} })
    await vi.waitFor(() => expect(text('.selected-values')).toContain('85.0'))
    expect(order[0]).toBe(5)
    expect(text('.results-head [role=status]')).toContain('1 of 8 times')
    expect(all('[data-object]').map((row) => row.dataset.object)).toEqual(['line'])
    last.open()
    await vi.waitFor(() => expect(all('[data-object]').map((row) => row.dataset.object)).toEqual(['trafo']), { timeout: 3000 })
  })
})

// [utest->dsn~ui-results-layout~1]
describe('a long period', () => {
  const week = from('2030-01-14T23:00:00Z', 672, 15)
  it('starts with the day of the selected time, and reads only this day', async () => {
    const asked = new Set()
    const { place } = await open(week, (i) => { asked.add(i); return found(50) }, `&scenarioTime=${week[200]}`)
    expect([asked.size, asked.has(200)]).toEqual([96, true])
    click(document.querySelector('[aria-label="Next period"]'))
    expect(place).toMatchObject({ time: '' })
    await vi.waitFor(() => expect(asked.size).toBe(192))
  })
  it('can show all times in the figures, and one part of them in the table', async () => {
    await open(week, (i) => found(i === 600 ? 130 : 50), '&day=all')
    expect(text('.results-head [role=status]')).toBe('✖ Limits violated for 0.25 of 168 h')
    expect(text()).toContain('The figures, the upper curve and the duration apply to all 672 times.')
    expect(text('.over-time th.sum')).toContain('in all 672 times')
    expect(all('.over-time thead th[data-c]').length).toBeLessThanOrEqual(25)
    expect(cellsOf('line').some((cell) => cell.classList.contains('over'))).toBe(true)
  })
  it('shows the complete period in a curve of its own, and a click selects a day', async () => {
    const { place } = await open(week, (i) => found(i === 600 ? 130 : i === 100 ? 104 : 50), '&day=all')
    const days = all('.period-parts button')
    expect(days.filter((item) => /^\d{4}-\d\d-\d\d, limit violated$/.test(item.getAttribute('aria-label')))).toHaveLength(2)
    expect(days.filter((item) => item.textContent.includes('✖'))).toHaveLength(2)
    expect(days.filter((item) => item.getAttribute('aria-pressed') === 'true')).toHaveLength(1)
    click(days.find((item) => item.textContent.includes('✖')))
    expect(place).toMatchObject({ time: week[100], day: 'all' })
    expect(cellsOf('line').filter((cell) => cell.classList.contains('over')).map((cell) => cell.textContent)).toEqual(['104'])
    expect(text('.period-curve .name')).toContain('130 at most')
  })
  it('tells which setting stops all times together', async () => {
    setLimits({ maxValues: 300 })
    await open(week, () => found(50), '&day=all')
    await vi.waitFor(() => expect(text()).toContain('The page cannot show all times together.'))
    expect(text()).toContain('nmm.ui.max-values')
    expect(all('[role=gridcell]').length).toBeGreaterThan(0)
  })
})

// [utest->dsn~ui-results-drawing~1]
describe('the drawing', () => {
  const places = { substations: ['A'], endsOf: new Map(), stationsOf: (object) => object === 'trafo' ? ['A'] : [] }
  const drawing = (change) => ({ kind: 'diagram', graphs: ['diagrams'], id: 'd1', title: 'Overview', others: [{ id: 'd1', name: 'Overview' }, { id: 'd2', name: 'Detail' }], places, items: [{ object: 'line', points: [[0, 0], [100, 0]] }, { object: 'A', points: [[0, 0]] }], ...change })
  const day = from('2030-01-15T00:00:00Z', 2, 60)
  it('shows the problems, selects them, and leads to the large drawing', async () => {
    mock.drawing = async () => drawing()
    const { place } = await open(day, () => found(104, { trafo: 85, voltage: 430 }))
    await vi.waitFor(() => expect(document.querySelector('svg.small')).toBeTruthy())
    expect(document.querySelector('svg.small').getAttribute('aria-label')).toMatch(/2 objects with a violated limit, 1 near the limit/)
    expect(text('.results-drawing .absent')).toBe('Not in this drawing: The level')
    click(document.querySelector('svg.small .load3'))
    expect(place.chosen).toBe('trafo')
    const link = new URL(all('.results-drawing a')[0].getAttribute('href'), 'http://a').searchParams
    expect(Object.fromEntries(link)).toMatchObject({ view: 'diagram', object: 'd1', chosen: 'trafo', mode: 'loading', scenarioTime: day[0] })
    const select = document.querySelector('.results-drawing select')
    select.value = 'd2'
    select.dispatchEvent(new Event('change', { bubbles: true }))
    flushSync()
    expect(place.object).toBe('d2')
  })
  it('uses a diagram of a different time, and opens it only at a time that contains it', async () => {
    // The page starts with the first time. Only the second one contains the diagram.
    mock.graphs = (time) => time === day[1] ? ['diagrams'] : []
    mock.drawing = async ({ graphs }) => graphs.length ? drawing() : drawing({ kind: 'calculated', graphs: [], id: '', title: 'Grid', others: [] })
    await open(day, () => found(104))
    const link = () => all('.results-drawing a')[0]
    await vi.waitFor(() => expect(text('.results-drawing')).toContain('Overview'))
    expect(link().textContent).toBe('Open a diagram')
    expect(new URL(link().getAttribute('href'), 'http://a').searchParams.get('object')).toBeFalsy()
    click(cellsOf('line')[1])
    expect(link().textContent).toBe('Open the diagram')
    expect(new URL(link().getAttribute('href'), 'http://a').searchParams.get('object')).toBe('d1')
  })
  it('uses the time with the data of all authorities', async () => {
    mock.models = (time) => (time === day[1] ? ['north', 'belgovia'] : ['north']).map((mas) => ({ graph: 'cgmes:model:EQ', mas }))
    mock.drawing = async ({ report }) => drawing({ kind: 'calculated', graphs: [], id: '', title: report.models.length > 1 ? 'Two grids' : 'One grid', others: [] })
    await open(day, () => found(104))
    await vi.waitFor(() => expect(text('.results-drawing')).toContain('Two grids'))
  })
  it('is absent without a place', async () => {
    await open(day, () => found(50))
    await vi.waitFor(() => expect(document.querySelector('.results-drawing')).toBeNull())
    expect(cellsOf('line').length).toBeGreaterThan(0)
  })
  it('tells an error, and the user can try again', async () => {
    mock.drawing = async () => { throw new Error('No answer') }
    await open(day, () => found(50))
    await vi.waitFor(() => expect(text('.results-drawing')).toContain('The page cannot show the drawing. No answer'))
    expect(cellsOf('line').length).toBeGreaterThan(0)
    mock.drawing = async () => drawing()
    await press('Try again')
    await vi.waitFor(() => expect(document.querySelector('svg.small')).toBeTruthy())
    expect(text('.results-drawing')).not.toContain('cannot show')
  })
  it('never shows an object without a complete value as good', async () => {
    mock.drawing = async () => drawing()
    const { place } = await open(day, (i) => found(50, i ? { notCompared: new Set(['line']) } : { trafo: null, notCompared: new Set(['trafo']) }), `&state=all&time=${day[0]}&chosen=trafo`)
    await vi.waitFor(() => expect(document.querySelector('svg.small .spot')).toBeTruthy())
    expect(all('svg.small .spot').map((item) => [item.classList.contains('unknown'), item.querySelector('title').textContent])).toEqual([[true, 'The trafo: not compared']])
    expect(text('.worst tbody tr.chosen')).toMatch(/The trafo.*\? not compared/)
    expect(text('.ranges button')).toBe('1 ? not compared at this time')
    expect(document.querySelector('svg.small').getAttribute('aria-label')).toContain('1 not compared')
    click(cellsOf('line')[1])
    expect(place).toMatchObject({ chosen: 'line', time: day[1] })
    expect(all('svg.small .spot').map((item) => [item.classList.contains('unknown'), item.querySelector('title').textContent])).toEqual([[true, 'The line: 50 %, not completely compared']])
    expect(text('.worst tbody tr.chosen')).toMatch(/\? not completely compared: 50\.0/)
    expect(document.querySelector('.worst tr.chosen .meter').className).toMatch(/unknown/)
  })
  it('tells that a time has no result', async () => {
    mock.drawing = async () => drawing()
    await open(day, (i) => i ? NONE : found(50), `&time=${day[1]}&chosen=line`)
    await vi.waitFor(() => expect(document.querySelector('svg.small')).toBeTruthy())
    expect(text('.results-drawing .notice')).toBe('– No result at this time')
    expect(document.querySelector('svg.small').getAttribute('aria-label')).toMatch(/: no result\. /)
    expect(document.querySelector('svg.small .spot').classList.contains('unknown')).toBe(true)
    click(cellsOf('line')[0])
    expect(document.querySelector('.results-drawing .notice')).toBeNull()
  })
})

// [utest->dsn~ui-results-layout~1]
describe('the page', () => {
  it('gives the bar the time with which it starts', async () => {
    const times = from('2030-01-15T00:00:00Z', 3, 60)
    mock.answer = async (time) => found(time === times[2] ? 90 : 50)
    const page = show(Results, { search: `?dataset=grid&view=results&scenarioTime=${times[0]}`, data: dataOf(times) })
    await vi.waitFor(() => expect(page.props.navigate).toHaveBeenCalledWith({ time: times[2], scenarioTime: times[2] }, true))
    expect(text('.selected-values h2')).toContain('worst time')
  })
  it('selects the same time in the bar, and follows the bar', async () => {
    const times = from('2030-01-15T00:00:00Z', 3, 60)
    mock.answer = async () => found(50)
    const page = show(Results, { search: `?dataset=grid&view=results&scenarioTime=${times[0]}`, data: dataOf(times) })
    await vi.waitFor(() => expect(cellsOf('line')).toHaveLength(3))
    await vi.waitFor(() => expect(text('.progress')).toBe(''))
    click(cellsOf('line')[2])
    expect(page.props.navigate).toHaveBeenLastCalledWith({ chosen: 'line', time: times[2], scenarioTime: times[2] }, true)
    page.change({ search: `?dataset=grid&view=results&scenarioTime=${times[1]}&time=${times[2]}` })
    expect(page.props.navigate).toHaveBeenLastCalledWith({ time: times[1], day: '' }, true)
  })
})
