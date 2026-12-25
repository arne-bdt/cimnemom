import { describe, expect, it } from 'vitest'
import * as cim from '@cimnemom/cim'
import * as diagrams from '@cimnemom/diagrams'
import * as drawing from '@cimnemom/drawing'
import * as maps from '@cimnemom/map'

const picture = { ...cim, ...drawing, ...diagrams, ...maps }
const { readClasses } = cim

const CIM = 'http://iec.ch/TC57/CIM100#'
const uri = (value) => ({ type: 'uri', value })
const literal = (value) => ({ type: 'literal', value: `${value}` })
const mark = (profile, name, parent, concrete = true) => ({ graph: uri(`cgmes:schema:${profile}`), class: uri(CIM + name), concrete: literal(concrete), described: literal(false), ...parent ? { parent: uri(CIM + parent) } : {} })
const point = (item, x, y, n) => ({ item: uri(item), x: literal(x), y: literal(y), ...n === undefined ? {} : { n: literal(n) } })

// [utest->dsn~ui-diagram~1]
describe('a diagram', () => {
  const classes = readClasses([mark('DL', 'Diagram'), mark('EQ', 'Breaker', 'ProtectedSwitch'), mark('EQ', 'ProtectedSwitch', 'Switch', false), mark('EQ', 'Switch', 'Breaker'), mark('EQ', 'Other')])
  it('comes from the profiles that contain diagrams', () => {
    expect(picture.sourcesOf(classes, ['cgmes:model:EQ', 'cgmes:model:DL'], 'Diagram')).toEqual([{ namespace: CIM, graphs: ['cgmes:model:DL'] }])
    expect(picture.sourcesOf(classes, ['cgmes:model:EQ'], 'Diagram')).toEqual([])
  })
  it('has the points in the correct sequence and the parts in the drawing order', () => {
    const { items, skipped } = picture.readDiagram([{ item: uri('b'), order: literal(2) }, { item: uri('a'), order: literal(1), object: uri('o'), rotation: literal(90) }, { item: uri('none') }],
      [point('a', 3, 4, 10), point('a', 1, 2, 9), point('b', 5, 6), point('b', '', 1), point('b', 'x', 1)])
    expect(items.map(({ id, points }) => [id, points])).toEqual([['a', [[1, 2], [3, 4]]], ['b', [[5, 6]]]])
    expect(items[0]).toMatchObject({ object: 'o', rotation: 90, isPolygon: false })
    expect(skipped).toBe(2)
  })
  it('has its top at the correct side for each orientation', () => {
    const read = (orientation) => picture.readDiagram([{ item: uri('a'), orientation: uri(`${CIM}OrientationKind.${orientation}`) }], [point('a', 1, 2)]).items[0].points
    expect([read('negative'), read('positive')]).toEqual([[[1, 2]], [[1, -2]]])
  })
  it('has a usable size, also with one point or no point', () => {
    const items = [0, 10, 20].map((x) => ({ symbol: 'switch', points: [[x, 0]] }))
    expect(picture.sizeOf([...items, { symbol: 'route', points: [[0, 0], [1000, 0]] }])).toBe(6)
    for (const few of [[], items.slice(0, 1)]) {
      const box = picture.boxOf(few, picture.sizeOf(few))
      expect(box.width > 0 && box.height > 0 && Object.values(box).every(Number.isFinite)).toBe(true)
    }
  })
  it('shows only names that do not overlap, and the values first', () => {
    const item = (id, x, more) => ({ id, object: id, name: `name of ${id}`, symbol: 'breaker', points: [[x, 0]], ...more })
    const items = [item('a', 0), item('b', 5), item('c', 10, { value: '90 %' }), item('d', 500), item('e', 900, { symbol: 'dot' }), item('f', 2000, { points: [[2000, 0], [2005, 0]], symbol: 'line' })]
    expect(picture.labelsOf(items, 1, 10).map(({ text }) => text)).toEqual(['name of c · 90 %', 'name of d'])
    // With a larger drawing, all names fit.
    expect(picture.labelsOf(items, 0.01, 10)).toHaveLength(5)
  })
  it('finds the middle of a line with corners', () => {
    expect(picture.middle([[0, 0], [10, 0], [10, 30]])).toEqual({ length: 30, x: 10, y: 10, angle: 90 })
    expect(picture.middle([[0, 0], [10, 0]], false).angle).toBe(180)
    expect(picture.middle([[1, 1], [1, 1]])).toMatchObject({ x: 1, y: 1 })
  })
  it('keeps the point below the pointer during a zoom', () => {
    const whole = { x: 0, y: 0, width: 100, height: 50 }
    expect(picture.zoom(whole, whole, 0.5, 100, 0)).toEqual({ x: 50, y: 0, width: 50, height: 25 })
    expect(picture.zoom(whole, whole, 1000).width).toBe(200)
  })
})

// [utest->dsn~ui-map~1]
describe('a map', () => {
  const place = (item, system) => ({ item: uri(item), object: uri(`${item}-object`), system: literal(system) })
  const WGS = 'urn:ogc:def:crs:EPSG::4326'
  it('uses the Mercator projection for longitude and latitude', () => {
    const { items, hasDegrees, hidden } = picture.readMap([place('a', WGS), place('b', 'other')], [point('a', 10, 50), point('b', 500000, 5000000)])
    expect([hasDegrees, hidden, items.length]).toEqual([true, 1, 1])
    expect(items[0].points[0][0]).toBe(10)
    expect(items[0].points[0][1]).toBeCloseTo(-57.91, 2)
  })
  it('shows different coordinates without degrees', () => {
    expect(picture.readMap([place('b', 'other')], [point('b', 5, 6)])).toMatchObject({ hasDegrees: false, system: 'other', hidden: 0, items: [{ points: [[5, -6]] }] })
    expect(picture.readMap([place('a', WGS)], [point('a', 500000, 50)]).hasDegrees).toBe(false)
  })
  it('has lines for the degrees', () => {
    const [left, top] = picture.project([-1.2, 51.2])
    const [right, bottom] = picture.project([1.2, 49.8])
    const lines = picture.degreeLines({ x: left, y: top, width: right - left, height: bottom - top })
    expect(lines.x.map(({ text }) => text)).toEqual(['1.0° W', '0.5° W', '0.0° E', '0.5° E', '1.0° E'])
    expect(lines.y.map(({ text }) => text)).toEqual(['50.0° N', '50.5° N', '51.0° N'])
  })
})
