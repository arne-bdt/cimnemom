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

// [utest->dsn~ui-diagram~3]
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
    const labels = picture.labelsOf(items, 1, 10)
    expect(labels.map(({ text }) => text).slice(0, 1)).toEqual(['name of c · 90 %'])
    expect(labels.map(({ text }) => text)).toContain('name of d')
    const boxes = labels.map(({ x, y, text }) => [x, x + text.length * 6.4, y - 13, y])
    boxes.forEach((a, i) => boxes.slice(i + 1).forEach((b) => expect(a[0] < b[1] && a[1] > b[0] && a[2] < b[3] && a[3] > b[2]).toBe(false)))
    // With a larger drawing, all names fit.
    expect(picture.labelsOf(items, 0.01, 10)).toHaveLength(5)
  })
  it('puts a name to a place where it hides no symbol and no line', () => {
    const item = (id, x, y, more) => ({ id, object: id, name: `name of ${id}`, symbol: 'breaker', points: [[x, y]], ...more })
    const [right] = picture.labelsOf([item('a', 0, 0)], 1, 10)
    expect(right.x).toBeGreaterThan(0)
    // A symbol without a name is at the right side.
    const [left] = picture.labelsOf([item('a', 0, 0), item('b', 30, -10, { name: '' })], 1, 10)
    expect(left.x + left.text.length * 6.4).toBeLessThan(0)
    // The title of a busbar moves above its line.
    const line = item('line', 0, 0, { name: '', symbol: 'line', points: [[20, -3], [300, -3]] })
    expect(picture.labelsOf([item('t', 0, 0, { symbol: 'text' }), line], 1, 10)[0].y).toBeLessThan(-3)
    // At the edge of the visible area, the name goes to the inner side.
    expect(picture.labelsOf([item('a', 95, 50)], 1, 10, { x: -100, y: 0, width: 200, height: 100 })[0].x).toBeLessThan(95)
  })
  it('shows the highest loading first, and only the value if the name has no place', () => {
    const item = (id, percent, x) => ({ id, object: id, name: `a very long name of the line ${id}`, value: `${percent} %`, loading: { percent }, symbol: 'line', points: [[x, 0], [x, 30]] })
    const texts = picture.labelsOf([20, 110, 30, 40, 50, 60, 70, 80].map((percent, i) => item(`${i}`, percent, i * 12)), 1, 10).map(({ text }) => text)
    expect(texts[0]).toBe('a very long name of the line 1 · 110 %')
    expect(texts.some((text) => /^\d+ %$/.test(text))).toBe(true)
  })
  it('cuts no name at the edge, and puts the name of a line beside a free part', () => {
    const symbol = (id, x, y) => ({ id, object: id, name: 'A long name', symbol: 'switch', points: [[x, y]] })
    const view = { x: 0, y: 0, width: 300, height: 200 }
    const labels = picture.labelsOf([symbol('left', 2, 100), symbol('top', 150, 2), symbol('outside', 400, 100)], 1, 10, view)
    expect(labels.map(({ id }) => id).sort()).toEqual(['left', 'top'])
    for (const { x, y } of labels) {
      expect(x).toBeGreaterThanOrEqual(0)
      expect(y).toBeGreaterThanOrEqual(13)
    }
    // Two titles in one row have a gap, or one of them uses a different row.
    const title = (id, x) => ({ id, object: id, name: 'ABCDEFGHIJ', symbol: 'text', points: [[x, 50]] })
    const [first, second] = picture.labelsOf([title('a', 0), title('b', 68)], 1, 10)
    expect(second.y === first.y && second.x - first.x < 72).toBe(false)
    // Symbols hide the area around the middle of the line.
    const around = Array.from({ length: 13 }, (_, i) => ({ ...symbol(`s${i}`, 50 + i * 10, 100), name: '' }))
    const [line] = picture.labelsOf([{ id: 'line', object: 'line', name: 'L1', points: [[0, 100], [500, 100]] }, ...around, ...around.map((item, i) => ({ ...item, id: `t${i}`, points: [[200 + i * 8, 100]] }))], 1, 30).filter(({ id }) => id === 'line')
    expect(Math.abs(line.x - 250)).toBeGreaterThan(50)
  })
  it('knows if a line goes through an area', () => {
    const area = [0, 10, 0, 10]
    expect([picture.crosses([-5, 5], [20, 5], area), picture.crosses([-5, -5], [20, 20], area), picture.crosses([-5, 8], [3, 20], area), picture.crosses([20, 0], [20, 10], area), picture.crosses([5, 5], [5, 5], area)]).toEqual([true, true, false, false, true])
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
  it('gives one position for each wanted object, and ignores wrong numbers', () => {
    const at = (object, x, y, n) => ({ object: uri(object), x: literal(x), y: literal(y), ...n === undefined ? {} : { n: literal(n) } })
    const found = picture.readPositions([at('a', 12, 50, 2), at('a', 10, 40, 1), at('b', 'x', 1), at('b', 500000, 5000000), at('c', 1, 1)], new Set(['a', 'b', 'd']))
    // A degree of latitude is longer. Other coordinates are in meters.
    expect(Object.fromEntries(found)).toEqual({ a: [10, -60], b: [500000, -5000000] })
  })
  it('shows an object with an area around it', () => {
    const whole = { x: 0, y: 0, width: 1000, height: 500 }
    const area = picture.around({ points: [[900, 400]] }, whole, 2)
    expect([area.x + area.width / 2, area.y + area.height / 2]).toEqual([900, 400])
    expect(area.width >= 60 && area.width < 1000 && area.height >= area.width / 2).toBe(true)
    expect([[900, 400], [0, 0]].map((point) => picture.isVisible({ points: [point] }, area))).toEqual([true, false])
  })
  it('has lines for the degrees', () => {
    const [left, top] = picture.project([-1.2, 51.2])
    const [right, bottom] = picture.project([1.2, 49.8])
    const lines = picture.degreeLines({ x: left, y: top, width: right - left, height: bottom - top })
    expect(lines.x.map(({ text }) => text)).toEqual(['1.0° W', '0.5° W', '0.0° E', '0.5° E', '1.0° E'])
    expect(lines.y.map(({ text }) => text)).toEqual(['50.0° N', '50.5° N', '51.0° N'])
  })
})
