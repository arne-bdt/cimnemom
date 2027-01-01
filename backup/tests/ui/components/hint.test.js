// @vitest-environment happy-dom
import { flushSync, mount, unmount } from 'svelte'
import { afterEach, describe, expect, it } from 'vitest'
import Author from '../../../src/ui/parts/Author.svelte'
import Legend from '../../../src/ui/parts/Legend.svelte'
import HintHost from './HintHost.svelte'

let page
const open = (part, props = {}) => { page = mount(part, { target: document.body, props }); flushSync() }
afterEach(() => { unmount(page); document.body.innerHTML = '' })

// [utest->dsn~ui-short-text~1]
describe('the sign for an explanation', () => {
  const sign = () => document.querySelector('button')
  const text = () => document.getElementById(sign().getAttribute('aria-controls'))
  it('has a name with its subject, and opens and closes its text', () => {
    open(HintHost)
    expect(sign().getAttribute('aria-label')).toBe('Help for the name')
    expect([text().hidden, sign().getAttribute('aria-expanded')]).toEqual([true, 'false'])
    sign().click()
    flushSync()
    expect([text().hidden, sign().getAttribute('aria-expanded'), text().textContent]).toEqual([false, 'true', 'Each name occurs one time.'])
    sign().dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }))
    flushSync()
    expect(text().hidden).toBe(true)
    expect(document.activeElement).toBe(sign())
  })
})

describe('a legend', () => {
  it('contains only the marks that the page shows', () => {
    open(Legend, { types: ['missing'] })
    expect(document.querySelectorAll('li')).toHaveLength(1)
    expect(document.body.textContent).toContain('a model that nobody imported')
  })
  it('is absent without a mark', () => {
    open(Legend, { types: [] })
    expect(document.querySelector('ul')).toBeNull()
  })
})

describe('the name of the user without a login', () => {
  it('is one line until the user changes it', () => {
    open(Author, { author: 'Mona' })
    expect(document.querySelector('input')).toBeNull()
    expect(document.body.textContent).toContain('as Mona')
    document.querySelector('button').click()
    flushSync()
    expect(document.querySelector('input').value).toBe('Mona')
  })
  it('is a field if it is not known', () => {
    open(Author, { author: '' })
    expect(document.querySelector('input')).not.toBeNull()
  })
})
