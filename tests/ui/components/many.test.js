// @vitest-environment happy-dom
import { readClasses } from '@cimnemom/cim'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import * as access from '../../../src/ui/lib/access.js'
import { readSelection } from '../../../src/ui/lib/model.js'
import { NO_UNITS } from '../../../src/ui/lib/terms.svelte.js'
import { isUnsaved } from '../../../src/ui/lib/unsaved.svelte.js'
import Many from '../../../src/ui/pages/Many.svelte'
import { close, enter, gate, json, press, rows, serve, show } from './page.svelte.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const FLOAT = 'http://www.w3.org/2001/XMLSchema#float'
const EQ = 'cgmes:model:EQ:a:1'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const [ONE, TWO] = ['1', '2'].map((digit) => `urn:uuid:${digit.repeat(8)}-0000-4000-8000-000000000000`)
const session = { login: false, user: null, rights: ['READ', 'EDIT'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: null }
const search = `?dataset=grid&view=table&at=branch%3Dtemporary-a&into=main&type=${encodeURIComponent(`${CIM}Load`)}`
let data
beforeEach(() => {
  access.setSession(session)
  const classes = readClasses([{ graph: uri('cgmes:schema:EQ'), class: uri(`${CIM}Load`), concrete: literal('true'), described: literal('false') }])
  data = { dataset: 'grid', base: '/grid', commit: 'c1', session, entries: [], refs: [], schema: async () => classes }
})
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

/** A service with two loads. It keeps their values. */
function service(special = () => undefined) {
  const stored = { [ONE]: '10', [TWO]: '20' }
  const requests = serve(async (line, body) => {
    const answer = await special(line, body)
    if (answer) return answer
    if (line.includes('/context?')) return json({ commit: 'c1', models: [{ graph: 'cgmes:model:EQ', data: EQ, mas: 'a', profile: 'EQ', uses: [] }], leftOut: [], missing: [] })
    if (line.includes('/update?')) {
      for (const [, object, value] of body.slice(body.indexOf('INSERT')).matchAll(/<(urn:uuid:[^>]+)> [^"]*Load\\?\.p>? "([^"]+)"/g)) stored[object] = value
      return json({ id: 'c2' })
    }
    if (!line.includes('/sparql')) return undefined
    if (body.includes('AS ?count')) return rows([{ graph: uri('cgmes:model:EQ'), type: uri(`${CIM}Load`), count: literal('2') }])
    if (body.includes('?multiplicity')) return rows(['Load.p', 'Load.q'].map((name) => ({ class: uri(`${CIM}Load`), graph: uri('cgmes:schema:EQ'), property: uri(CIM + name), range: uri(FLOAT) })))
    if (body.startsWith('SELECT ?object WHERE')) return rows([ONE, TWO].map((object) => ({ object: uri(object) })))
    if (body.startsWith('SELECT ?object ?graph ?property ?value')) return rows([ONE, TWO].flatMap((object) => [['http://www.w3.org/1999/02/22-rdf-syntax-ns#type', uri(`${CIM}Load`)], [`${CIM}Load.p`, { ...literal(stored[object]), datatype: FLOAT }]]
      .map(([property, value]) => ({ object: uri(object), graph: uri(EQ), property: uri(property), value }))))
    return rows([])
  })
  return { stored, requests }
}
const cells = () => [...document.querySelectorAll('input.cell')]
const valuesOf = () => cells().map(({ value }) => value)
async function showTable() {
  const page = show(Many, { search, data })
  // The application gives the page new data after a reload.
  page.props.reload.mockImplementation(() => page.change({ data: { ...data } }))
  await vi.waitFor(() => expect(cells().length).toBeGreaterThan(1))
  return page
}

// [utest->dsn~ui-table~6]
describe('the editable table', () => {
  it('keeps the values that the user enters while it sends others', async () => {
    const update = gate()
    const { stored } = service(async (line) => { if (line.includes('/update?')) await update.wait })
    const page = await showTable()
    enter(cells()[0], '11')
    await press('Add to your changes')
    // A different cell, and the same cell again
    enter(cells()[1], '21')
    enter(cells()[0], '12')
    update.open()
    await vi.waitFor(() => expect(page.props.reload).toHaveBeenCalled())
    expect(stored).toEqual({ [ONE]: '11', [TWO]: '20' })
    await vi.waitFor(() => expect(document.querySelector('[aria-busy=true]')).toBeNull())
    expect(valuesOf()).toEqual(['12', '21'])
    await press('Add to your changes')
    await vi.waitFor(() => expect(stored).toEqual({ [ONE]: '12', [TWO]: '21' }))
    await vi.waitFor(() => expect(cells().some((cell) => cell.classList.contains('changed'))).toBe(false))
  })
  it('keeps all values if the service rejects them', async () => {
    service((line) => line.includes('/update?') ? json({ detail: 'busy' }, { status: 503 }) : undefined)
    await showTable()
    enter(cells()[0], '11')
    await press('Add to your changes')
    await vi.waitFor(() => expect(document.body.textContent).toContain('Not successful'))
    expect(valuesOf()).toEqual(['11', '20'])
  })
})

// [utest->dsn~ui-unsaved~3]
describe('the input of the table', () => {
  const HOURS = [14, 15].map((hour) => `2026-03-01T${hour}:30:00Z`)
  it('belongs to one scenario time and to the selected authorities', async () => {
    service()
    const page = await showTable()
    for (const more of [`&scenarioTime=${HOURS[1]}`, `&scenarioTime=${HOURS[1]}&mas=a`]) {
      enter(cells()[0], '11')
      page.change({ search: search + more })
      await vi.waitFor(() => expect(valuesOf()).toEqual(['10', '20']))
    }
  })
  it('needs a question before the user leaves, but not for the next page of the table', async () => {
    service()
    await showTable()
    expect(isUnsaved()).toBe(false)
    enter(cells()[0], '11')
    expect([isUnsaved(), isUnsaved(readSelection(`${search}&page=1`)), isUnsaved(readSelection(`${search}&scenarioTime=${HOURS[0]}`)), isUnsaved(readSelection('?dataset=grid'))]).toEqual([true, false, true, true])
    close()
    expect(isUnsaved()).toBe(false)
  })
})

// [utest->dsn~ui-problems~2]
it('a CSV file with units is not complete without them', async () => {
  let isDown = true
  service((line, body) => isDown && body?.includes('?stereotype') ? json({}, { status: 503 }) : undefined)
  const save = vi.spyOn(URL, 'createObjectURL').mockReturnValue('blob:x')
  await showTable()
  const units = [...document.querySelectorAll('label')].find((label) => label.textContent.includes('Line with the units')).querySelector('input')
  if (!units.checked) units.click()
  await press('Export as CSV')
  await vi.waitFor(() => expect(document.body.textContent).toContain(NO_UNITS))
  expect(save).not.toHaveBeenCalled()
  isDown = false
  await press('Export as CSV')
  await vi.waitFor(() => expect(save).toHaveBeenCalled())
})
