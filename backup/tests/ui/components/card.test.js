// @vitest-environment happy-dom
import { flushSync } from 'svelte'
import { afterEach, expect, it, vi } from 'vitest'
import Card from '../../../src/ui/parts/Card.svelte'
import { close, json, rows, serve, show } from './page.svelte.js'

afterEach(() => { close(); vi.unstubAllGlobals() })

// [utest->dsn~ui-problems~2]
it('shows a preview again after a problem', async () => {
  let isDown = true
  serve(async (line) => line.includes('/sparql') ? rows([]) : isDown ? json({ detail: 'busy' }, { status: 503 }) : json({ commit: 'c', models: [], leftOut: [], missing: [] }))
  const data = { dataset: 'grid', base: '/grid', commit: 'c', entries: [], schema: async () => new Map() }
  const { terms, props } = show(Card, { search: '?view=objects', data })
  const anchor = document.body.appendChild(document.createElement('a'))
  const preview = () => { terms.toggle(anchor, { object: { iri: 'urn:uuid:1', name: 'T1' }, selection: props.selection }); flushSync() }
  preview()
  await vi.waitFor(() => expect(document.body.textContent).toContain('The values are not available.'))
  isDown = false
  preview()
  preview()
  await vi.waitFor(() => expect(document.body.textContent).toContain('No type'))
})
