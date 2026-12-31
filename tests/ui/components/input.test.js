// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { readClasses } from '@cimnemom/cim'
import * as access from '../../../src/ui/lib/access.js'
import { readSelection } from '../../../src/ui/lib/model.js'
import { rememberEdit } from '../../../src/ui/lib/session.js'
import { isUnsaved } from '../../../src/ui/lib/unsaved.svelte.js'
import App from '../../../src/ui/App.svelte'
import Archives from '../../../src/ui/pages/Archives.svelte'
import Changes from '../../../src/ui/pages/Changes.svelte'
import CopyObject from '../../../src/ui/pages/CopyObject.svelte'
import Edit from '../../../src/ui/pages/Edit.svelte'
import Permissions from '../../../src/ui/pages/Permissions.svelte'
import Review from '../../../src/ui/pages/Review.svelte'
import ChangeSet from '../../../src/ui/parts/ChangeSet.svelte'
import NoticeForm from '../../../src/ui/parts/NoticeForm.svelte'
import ProjectForm from '../../../src/ui/parts/ProjectForm.svelte'
import { close, enter, json, open, press, rows, serve, show } from './page.svelte.js'

const CIM = 'http://iec.ch/TC57/CIM100#'
const EQ = 'cgmes:model:EQ:a:1'
const ONE = 'urn:uuid:11111111-0000-4000-8000-000000000000'
const TYPE = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#type'
const FLOAT = 'http://www.w3.org/2001/XMLSchema#float'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value })
const session = { login: false, user: null, rights: ['READ', 'EDIT', 'APPROVE', 'CONFIGURE', 'GRANT'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: null }
const classRows = [{ graph: uri('cgmes:schema:EQ'), class: uri(`${CIM}Load`), concrete: literal('true'), described: literal('false') }]
const data = { dataset: 'grid', base: '/grid', commit: 'c1', session, entries: [], archives: [], datasets: ['grid'], refs: [{ type: 'branch', name: 'main' }, { type: 'branch', name: 'plan' }], schema: async () => readClasses(classRows) }
const patch = `A <${ONE}> <${CIM}IdentifiedObject.name> "new" <${EQ}> .\n`
/** A service with one load, and an edit that has no change or one change. */
const service = ({ changes = patch, settings = () => json([]) } = {}) => serve((line, body = '') => {
  if (/GET \/session/.test(line)) return json(session)
  if (/GET \/datasets/.test(line)) return json(['grid'])
  if (/GET \/settings/.test(line)) return settings()
  if (/GET \/limits/.test(line)) return json({})
  if (/version\/refs/.test(line)) return json([{ type: 'branch', name: 'main' }, { type: 'branch', name: 'temporary-a' }])
  if (/\/version\/changes/.test(line)) return new Response(changes, { headers: { ETag: '"c2"', 'SPARQL-VC-Bases': 'c1' } })
  if (/\/models\?/.test(line)) return json([{ kind: 'grid', data: { data: EQ, mas: 'a', profile: 'EQ', scenarioTime: '', uses: [] }, missing: [], exchanged: [] }], { headers: { ETag: '"c1"' } })
  if (/\/context\?/.test(line)) return json({ commit: 'c1', models: [{ graph: 'cgmes:model:EQ', data: EQ, mas: 'a', profile: 'EQ', uses: [] }], leftOut: [], missing: [] })
  if (/\/gates/.test(line)) return json({ gates: [], isLimited: false })
  if (/\/permissions\/history/.test(line)) return json([])
  if (/\/permissions/.test(line)) return json({ grants: { grants: [], rulesRoles: [] } }, { headers: { ETag: '"1"' } })
  if (/GET \/notice/.test(line)) return json({ text: 'Old text' })
  if (!/\/sparql/.test(line)) return undefined
  if (body.includes('DISTINCT ?property ?domain')) return rows([])
  if (body.includes('?multiplicity')) return rows([{ class: uri(`${CIM}Load`), graph: uri('cgmes:schema:EQ'), property: uri(`${CIM}Load.p`), range: uri(FLOAT) }])
  if (body.includes('?concrete')) return rows(classRows)
  if (/^SELECT (\?graph|\?object \?graph) \?property \?value/.test(body) && body.includes(ONE) || /^SELECT \?graph \?object \?property/.test(body)) return rows([[TYPE, uri(`${CIM}Load`)], [`${CIM}Load.p`, { ...literal('10'), datatype: FLOAT }]].map(([property, value]) => ({ object: uri(ONE), graph: uri(EQ), property: uri(property), value })))
  return rows([])
})
beforeEach(() => { localStorage.clear(); sessionStorage.clear(); access.setSession(session); vi.stubGlobal('EventSource', class { addEventListener() {} close() {} }) })
afterEach(() => { close(); vi.unstubAllGlobals(); access.setSession(null) })

const labelled = (label) => { const found = [...document.querySelectorAll('label')].find((item) => item.textContent.trim().startsWith(label)); return found?.querySelector('input, textarea') ?? document.getElementById(found?.htmlFor) }
const edit = `?dataset=grid&view=edit&at=branch%3Dtemporary-a&into=main&object=${encodeURIComponent(ONE)}`

// [utest->dsn~ui-unsaved~3]
describe('the input of a form', () => {
  const user = { ...session }
  const set = { id: 's1', title: 'New line', branch: 'plan', into: 'main', status: 'DRAFT', author: 'Mona', closed: false, history: [] }
  it.each([
    ['a value of an object', Edit, edit, {}, () => document.querySelector('.fields input:not([type=checkbox])')],
    ['the name of a copy', CopyObject, edit.replace('view=edit', 'view=copy'), {}, () => labelled('Name')],
    ['the message of a commit', Changes, '?dataset=grid&view=changes&at=branch%3Dtemporary-a&into=main', {}, () => labelled('Message') ?? labelled('Description')],
    ['the comment of a proposal', Review, '?dataset=grid&view=review&at=branch%3Dplan', {}, () => labelled('Comment')],
    ['the comment of a review', ChangeSet, '?dataset=grid&view=review', { set, isBusy: false, run: () => {} }, () => labelled('Comment')],
    ['the title of a project', ProjectForm, '?dataset=grid&view=projects', { others: [], branches: ['main'], isBusy: false, text: 'Make', send: () => {} }, () => labelled('Title')],
    ['the notice', NoticeForm, '?dataset=grid&view=settings', {}, () => labelled('Notice')],
    ['the name of an archive', Archives, '?dataset=grid&view=archives', {}, () => labelled('Name')],
    ['a permission', Permissions, '?dataset=grid&view=permissions', {}, () => labelled('Applies to the dataset')],
  ])('needs a question before the user leaves: %s', async (_, Page, search, props, field) => {
    access.setSession(user)
    service()
    show(Page, { search, data, ...props })
    await vi.waitFor(() => expect(field(), document.body.textContent).toBeTruthy())
    await new Promise((next) => { setTimeout(next, 20) })
    expect(isUnsaved()).toBe(false)
    enter(field(), '42')
    expect([isUnsaved(), isUnsaved(readSelection('?dataset=grid&view=history'))]).toEqual([true, true])
    close()
    expect(isUnsaved()).toBe(false)
  })
  const start = async () => {
    rememberEdit({ dataset: 'grid', branch: 'temporary-a', into: 'main' })
    open(App, edit)
    const field = () => document.querySelector('.fields input:not([type=checkbox])')
    await vi.waitFor(() => expect(field(), document.body.textContent).toBeTruthy())
    return field
  }
  const question = () => document.querySelector('[role=dialog]')
  it('stays if the user selects an entry of the menu, or closes the window', async () => {
    service()
    const field = await start()
    const closing = () => { const event = new Event('beforeunload', { cancelable: true }); window.dispatchEvent(event); return event.defaultPrevented }
    expect(closing()).toBe(false)
    enter(field(), '42')
    expect(closing()).toBe(true)
    ;[...document.querySelectorAll('nav#menu a')].find((item) => item.textContent.trim() === 'History').click()
    flushSync()
    await vi.waitFor(() => expect(question()).toBeTruthy())
    await press('Stay')
    expect(location.search).toContain('view=edit')
    expect(field().value).toBe('42')
  })
  // [utest->dsn~ui-own-edits~2]
  it.each([['\n', 'Editing'], [patch, 'Not saved']])('decides with the changes about the mark in the bar', async (changes, expected) => {
    service({ changes })
    const field = await start()
    const mark = () => document.querySelector('.bar .edits')?.firstChild.nextSibling.textContent.trim()
    await vi.waitFor(() => expect(mark()).toContain(expected))
    await new Promise((next) => { setTimeout(next, 50) })
    expect(mark()).toContain(expected)
    enter(field(), '42')
    expect(mark()).toContain('Not saved')
  })
})
