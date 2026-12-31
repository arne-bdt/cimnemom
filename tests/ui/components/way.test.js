// @vitest-environment happy-dom
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest'
import { flushSync } from 'svelte'
import App from '../../../src/ui/App.svelte'
import { guard } from '../../../src/ui/lib/unsaved.js'
import { enterStep, forgetWay, keep, pushStep, replaceStep, startWay, wayBack } from '../../../src/ui/lib/way.svelte.js'
import { close, json, open, press, rows, serve } from './page.svelte.js'

const session = { login: false, user: null, rights: ['READ', 'EDIT', 'CONFIGURE'], roles: [], grants: [], protectedBranches: [], internalProfiles: [], content: 'STUDY' }
const service = (settings = []) => serve((line) => (
  /GET \/session/.test(line) ? json(session) : /GET \/datasets/.test(line) ? json(['grid']) : /GET \/settings/.test(line) ? json(settings) : /GET \/limits/.test(line) ? json({})
    : /version\/refs/.test(line) ? json([{ type: 'branch', name: 'main' }, { type: 'branch', name: 'work' }]) : /\/models\?/.test(line) ? json([], { headers: { ETag: '"c1"' } })
      : /\/sparql/.test(line) ? rows([]) : undefined))
beforeEach(() => { localStorage.clear(); sessionStorage.clear(); vi.stubGlobal('EventSource', class { addEventListener() {} close() {} }) })
afterEach(() => { close(); vi.unstubAllGlobals() })
/** The browser shows an earlier entry of its history. */
function goBack({ state, address }) {
  history.replaceState(state, '', address)
  window.dispatchEvent(new PopStateEvent('popstate', { state }))
  flushSync()
}
const here = () => ({ state: history.state, address: location.search })
const runs = '?dataset=grid&view=runs'
const field = (label) => [...document.querySelectorAll('label')].find((item) => item.textContent.startsWith(label))?.querySelector('select, input')
const select = (label, value) => { const list = field(label); list.value = value; list.dispatchEvent(new Event('change', { bubbles: true })) }
const link = (text) => [...document.querySelectorAll('a')].find((item) => item.textContent.trim() === text)

// [utest->dsn~ui-way-back~1]
describe('the way back', () => {
  it('shows a choice again that is not in the address', async () => {
    const requests = service()
    open(App, runs)
    await vi.waitFor(() => expect(field('Status')).toBeTruthy())
    select('Status', 'FAILED')
    await vi.waitFor(() => expect(keep('status', '').value).toBe('FAILED'))
    const list = here()
    link('History').click()
    await vi.waitFor(() => expect(location.search).toContain('view=history'))
    // The menu opens the page from its start.
    link('Workflows').click()
    flushSync()
    requests.length = 0
    goBack(list)
    await vi.waitFor(() => expect(requests.map(({ line }) => line).filter((line) => line.includes('status=FAILED'))).toHaveLength(1))
  })
  it('keeps the step if the user stays on a page with unsaved input', async () => {
    service()
    open(App, runs)
    await vi.waitFor(() => expect(field('Status')).toBeTruthy())
    const list = here()
    link('History').click()
    await vi.waitFor(() => expect(location.search).toContain('view=history'))
    const present = location.search
    const end = guard(() => true)
    try {
      goBack(list)
      await vi.waitFor(() => expect(document.querySelector('[role=dialog]')).toBeTruthy())
      expect(location.search).toBe(present)
      await press('Stay')
      expect(location.search).toBe(present)
    } finally { end() }
  })
})

// [utest->dsn~ui-way-back~1]
describe('the steps', () => {
  const list = '?view=objects&type=urn%3Aline&sort=-name&page=2'
  const start = (address) => { history.replaceState(null, '', address); return startWay(() => false) }
  afterEach(() => { forgetWay(); document.body.replaceChildren() })
  const page = (html) => { document.body.innerHTML = `<main>${html}</main>` }

  it('give a link to the list the sequence, the page and the filter of this list', () => {
    const end = start(list)
    pushStep('?view=object&object=urn%3A1')
    expect(new URLSearchParams(wayBack('?view=objects&type=urn%3Aline&mas=north').address).toString()).toBe('view=objects&type=urn%3Aline&page=2&sort=-name&mas=north')
    // A chain of objects still leads to the list.
    pushStep('?view=object&object=urn%3A2')
    expect(wayBack('?view=objects&type=urn%3Aline').address).toContain('sort=-name')
    expect(wayBack('?view=objects&type=urn%3Abreaker')).toBeNull()
    // The link decides if it has its own sequence.
    expect(wayBack('?view=objects&type=urn%3Aline&sort=name')).toBeNull()
    end()
  })
  it('do not lead to a list of a different task', () => {
    const end = start(list)
    pushStep('?view=validation')
    pushStep('?view=object&object=urn%3A1')
    expect(wayBack('?view=objects&type=urn%3Aline')).toBeNull()
    end()
  })
  it('keep the choices while the page stays the same, and not on a different page', () => {
    const end = start('?view=objects')
    const filter = keep('filter', '')
    filter.value = 'line'
    replaceStep('?view=objects&profile=EQ')
    expect(filter.value).toBe('line')
    pushStep('?view=objects&type=urn%3Aline')
    expect(filter.value).toBe('line')
    pushStep('?view=rules')
    expect(filter.value).toBe('')
    end()
  })
  it('give the focus and a mark to the line that the user left, and open the same parts', async () => {
    const content = '<details><summary>4 more</summary></details><table><tbody><tr><td><a href="?view=object&object=urn%3A1">T1</a></td></tr><tr><td><a href="?view=object&object=urn%3A2">T2</a></td></tr></tbody></table>'
    page(content)
    const end = start(list)
    document.querySelector('summary').dispatchEvent(new MouseEvent('click', { bubbles: true }))
    document.querySelector('details').open = true
    const first = here()
    pushStep('?view=object&object=urn%3A2', document.querySelectorAll('a')[1])
    page('<h1>T2</h1>')
    history.replaceState(first.state, '', first.address)
    const show = enterStep(() => false)
    page(content)
    show()
    await vi.waitFor(() => expect(document.activeElement.textContent).toBe('T2'))
    expect(document.querySelector('[data-last]').textContent).toBe('T2')
    expect(document.querySelector('details').open).toBe(true)
    window.dispatchEvent(new KeyboardEvent('keydown', { key: 'a' }))
    expect(document.querySelector('[data-last]')).toBeNull()
    end()
  })
  it('do not move the page any more after an input of the user', async () => {
    page('<a href="?x">X</a>')
    const end = start(list)
    const first = here()
    pushStep('?view=rules', document.querySelector('a'))
    history.replaceState(first.state, '', first.address)
    let isBusy = true
    enterStep(() => isBusy)()
    await new Promise((next) => { setTimeout(next, 50) })
    window.dispatchEvent(new Event('wheel'))
    isBusy = false
    await new Promise((next) => { setTimeout(next, 50) })
    expect(document.activeElement).toBe(document.body)
    end()
  })
  it('survive a reload of the window', () => {
    let end = start('?view=objects')
    keep('filter', '').value = 'line'
    window.dispatchEvent(new Event('pagehide'))
    end()
    const { state } = here()
    forgetWay()
    history.replaceState(state, '', '?view=objects')
    end = startWay(() => false)
    expect(keep('filter', '').value).toBe('line')
    end()
  })
})

const menuGroup = () => [...document.querySelectorAll('nav#menu button')].find((item) => item.textContent.includes('Manage'))
const isShown = () => !document.getElementById('pages-Manage').hidden
// [utest->dsn~ui-menu~6]
describe('the group "Manage" of the menu', () => {
  it('is closed until the user opens it, and stays open', async () => {
    service([{ name: 'menu', value: [], defaultValue: [], canChange: true, isOwn: false }])
    open(App, '?dataset=grid&view=history')
    await vi.waitFor(() => expect(field('Version')).toBeTruthy())
    expect([isShown(), menuGroup().getAttribute('aria-expanded')]).toEqual([false, 'false'])
    menuGroup().click()
    flushSync()
    expect([isShown(), menuGroup().getAttribute('aria-expanded')]).toEqual([true, 'true'])
    await vi.waitFor(() => expect(localStorage.getItem('cimnemom.settings')).toContain('Manage'))
  })
  it('is open on its own pages, and a click there has no effect on the setting', async () => {
    service([{ name: 'menu', value: [], defaultValue: [], canChange: true, isOwn: false }])
    open(App, '?dataset=grid&view=settings')
    await vi.waitFor(() => expect(field('Version')).toBeTruthy())
    expect(isShown()).toBe(true)
    menuGroup().click()
    flushSync()
    expect(isShown()).toBe(false)
    expect(localStorage.getItem('cimnemom.settings')).toBeNull()
    link('History').click()
    flushSync()
    expect(isShown()).toBe(false)
  })
})

// [utest->dsn~ui-context-bar~3]
// [utest->dsn~ui-local-time~3]
describe('the bar', () => {
  it('names each field for a screen reader, and tells the type of the data and the version', async () => {
    service()
    open(App, '?dataset=grid&view=history&at=branch%3Dwork')
    await vi.waitFor(() => expect(field('Version')).toBeTruthy())
    expect(field('Dataset').value).toBe('grid')
    expect(document.querySelector('.bar .content.study').textContent).toBe('Study')
    expect(document.querySelector('.bar .versions').classList.contains('other')).toBe(true)
    expect(document.querySelector('.bar .zone').textContent).toMatch(/^Time zone: /)
    const help = document.querySelector('.bar .help')
    expect(help.getAttribute('aria-label')).toBe('Help')
    help.click()
    flushSync()
    expect(document.querySelector('#help').textContent).toContain('All commits, imports and exports')
  })
})
