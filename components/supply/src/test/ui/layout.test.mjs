import assert from 'node:assert/strict'
import test from 'node:test'
import { layout } from '../../main/resources/ui.js'

test('the drawing is stable, and close places are neighbours', () => {
  const places = [...'ABCD'].map((id) => ({ id }))
  const line = (from, to) => ({ ends: [{ place: from }, { place: to }] })
  const chain = { places, lines: [line('A', 'B'), line('B', 'C'), line('C', 'D')] }
  const found = layout(chain)
  assert.deepEqual(found, layout(chain))
  for (const { x, y } of found.values()) assert.ok(x >= 0 && x <= 1 && y >= 0 && y <= 1)
  const order = places.toSorted((a, b) => found.get(a.id).x - found.get(b.id).x).map(({ id }) => id).join('')
  assert.ok(['ABCD', 'DCBA'].includes(order), order)
  assert.deepEqual(layout({ places: [{ id: 'A' }], lines: [] }).get('A'), { x: 0.5, y: 0.5 })
  assert.equal(layout({ places, lines: [] }).size, 4)
})
