/** The drawing of the grid: its substations, the lines between them, and the switch at each end of a line. The address "picture" supplies the content. */

const STYLE = `
.supply .numbers { display: flex; flex-wrap: wrap; gap: .25rem 1rem; padding-top: .75rem; }
.supply .numbers .open { color: var(--warning-text); font-weight: 600; }
.supply svg { display: block; }
.supply a > path, .supply rect, .supply .point { fill: none; stroke: var(--cds-text-secondary); stroke-width: 2; }
.supply .area { stroke: transparent; stroke-width: 20; fill: none; pointer-events: all; }
.supply text { fill: var(--cds-text-primary); font-size: .875rem; font-weight: 600; text-anchor: middle; paint-order: stroke; stroke: var(--card); stroke-width: 5px; stroke-linejoin: round; }
.supply .name { fill: var(--cds-text-secondary); font-size: .75rem; font-weight: 400; stroke-width: 8px; pointer-events: none; }
.supply .interrupted path:not(.area) { stroke: var(--warning); stroke-dasharray: 7 6; }
.supply .place rect { fill: var(--card); stroke: var(--cds-text-primary); }
.supply .place .full { fill: var(--cds-text-primary); stroke: none; }
.supply .switch path { fill: var(--cds-text-secondary); stroke: var(--card); stroke-width: 1.5; }
.supply .switch.open path { fill: var(--card); stroke: var(--warning); stroke-width: 2.5; }
.supply .switch.changed path { stroke: var(--mine); }
.supply .marked rect { stroke: var(--stop); stroke-dasharray: 5 3; }
.supply .marked .full { fill: var(--stop); stroke: none; }
.supply .place .sign { fill: var(--stop); stroke: var(--card); stroke-width: 1.5; }
.supply a:hover path:not(.area, .sign), .supply a:hover rect:not(.full) { stroke-width: 3.5; }
#app .supply a:focus-visible { outline: none; }
.supply a:focus-visible :is(path:not(.area, .sign), rect:not(.full)) { stroke: var(--cds-focus); stroke-width: 4; }
.supply .place.selected rect:not(.full) { stroke: var(--mine); stroke-width: 4; stroke-dasharray: none; }
.supply .route.selected path:not(.area) { stroke: var(--mine); stroke-width: 4; }
.supply .switch.selected .area { stroke: var(--mine); stroke-width: 2; }
`
/** The space for the names at the border, and the distance of a switch from its substation */
const [SIDE, TOP] = [84, 56]
const REACH = 50
/** Lines between the same two substations need this distance. */
const BETWEEN = 36
/** One substation with its symbol needs this square. If the screen has less space, there is no drawing. */
const SQUARE = 48

const isInterrupted = (line) => line.isOut || line.ends.some(({ isOpen }) => isOpen)

/**
 * Positions between 0 and 1, so that the distance of two places follows the number of lines between them.
 * The same grid always gives the same drawing, and the state of a switch has no effect.
 */
export function layout({ places, lines }, rounds = 150) {
  const index = new Map(places.map(({ id }, i) => [id, i]))
  const neighbours = places.map(() => new Set())
  for (const { ends: [one, other] } of lines) {
    neighbours[index.get(one.place)].add(index.get(other.place))
    neighbours[index.get(other.place)].add(index.get(one.place))
  }
  const distances = places.map((_, start) => {
    const found = new Map([[start, 0]])
    for (const [place, distance] of found) for (const next of neighbours[place]) if (!found.has(next)) found.set(next, distance + 1)
    return places.map((_, i) => found.get(i) ?? Math.sqrt(places.length) + 1)
  })
  let points = places.map((_, i) => { const angle = 2 * Math.PI * i / places.length - Math.PI / 2; return [Math.cos(angle), Math.sin(angle)] })
  for (let round = 0; round < rounds; round++) {
    points = points.map(([x, y], i) => {
      let [sumX, sumY, sum] = [0, 0, 0]
      points.forEach(([otherX, otherY], j) => {
        if (i === j) return
        const wanted = distances[i][j]
        const present = Math.hypot(x - otherX, y - otherY) || 1e-6
        const weight = 1 / wanted ** 2
        sumX += weight * (otherX + (x - otherX) * wanted / present)
        sumY += weight * (otherY + (y - otherY) * wanted / present)
        sum += weight
      })
      return sum ? [sumX / sum, sumY / sum] : [x, y]
    })
  }
  const range = (axis) => { const all = points.map((point) => point[axis]); return [Math.min(...all), Math.max(...all) - Math.min(...all)] }
  // A screen is wide, so the longer side is horizontal.
  const axes = range(1)[1] > range(0)[1] * 1.2 ? [1, 0] : [0, 1]
  const [[left, width], [top, height]] = axes.map(range)
  const scale = (value, start, size) => size < 1e-3 ? 0.5 : (value - start) / size
  return new Map(places.map(({ id }, i) => [id, { x: scale(points[i][axes[0]], left, width), y: scale(points[i][axes[1]], top, height) }]))
}

/** Each line as a curve, with a position for its name and for the switches at its ends. */
function curves(lines, at) {
  const groups = Map.groupBy(lines, ({ ends }) => ends.map(({ place }) => place).sort().join(' '))
  return [...groups.values()].flatMap((group) => group.map((line, i) => {
    const [from, to] = line.ends.map(({ place }) => at.get(place))
    const length = Math.hypot(to.x - from.x, to.y - from.y) || 1
    // All lines of a group bend in the same direction, also if their ends are in a different sequence.
    const shift = (i - (group.length - 1) / 2) * BETWEEN * 2 * (from.id < to.id ? 1 : -1)
    const bend = { x: (from.x + to.x) / 2 - (to.y - from.y) / length * shift, y: (from.y + to.y) / 2 + (to.x - from.x) / length * shift }
    const point = (t) => ['x', 'y'].map((axis) => (1 - t) ** 2 * from[axis] + 2 * t * (1 - t) * bend[axis] + t ** 2 * to[axis])
    const reach = Math.min(0.35, REACH / length)
    return { ...line, path: `M${from.x} ${from.y}Q${bend.x} ${bend.y} ${to.x} ${to.y}`, label: point(0.5), isLong: length > 190, ends: line.ends.map((end, side) => ({ ...end, at: point(side ? 1 - reach : reach) })) }
  }))
}

/** Make an element. An attribute without a value is absent, and "class" can be a list. */
function make(namespace, name, attributes, ...children) {
  const element = document.createElementNS(namespace, name)
  for (const [key, value] of Object.entries(attributes)) if (value) element.setAttribute(key, [value].flat().filter(Boolean).join(' '))
  element.append(...children.filter(Boolean))
  return element
}
const svg = (...all) => make('http://www.w3.org/2000/svg', ...all)
const html = (...all) => make('http://www.w3.org/1999/xhtml', ...all)

class Picture {
  #element
  #get
  #text
  #state = null
  #grid = null
  #key = ''

  constructor(element, { get, text }) {
    Object.assign(element, { className: 'supply' })
    this.#element = element
    this.#get = get
    this.#text = text
    new ResizeObserver(() => this.#draw()).observe(element.parentElement)
  }

  /** The pages call this after each change of these values. "round" is different if the data is new. */
  async show(state) {
    this.#state = state
    const key = [state.grid, state.at, state.round].join(' ')
    if (key !== this.#key) {
      this.#key = key
      const grid = await this.#get('picture', { grid: state.grid, at: state.at })
      // A later call is possibly faster.
      if (key !== this.#key) return
      this.#grid = { ...grid, positions: null }
    }
    this.#draw()
  }

  #draw() {
    if (!this.#grid) return
    // The focus stays on the same link.
    const focused = this.#element.contains(document.activeElement) ? document.activeElement.getAttribute('href') : null
    this.#element.replaceChildren(...this.#grid.lines.length ? [this.#numbers(), this.#drawing()].filter(Boolean) : [])
    if (focused) [...this.#element.querySelectorAll('a')].find((link) => link.getAttribute('href') === focused)?.focus()
  }

  #numbers() {
    const { places, lines } = this.#grid
    const open = lines.filter(isInterrupted).length
    return html('p', { class: 'numbers' }, html('span', {}, this.#text('substations', { count: places.filter(({ name }) => name !== null).length })),
      html('span', {}, this.#text('lines', { count: lines.length })), open && html('span', { class: 'open' }, this.#text('open-lines', { count: open })))
  }

  #drawing() {
    const width = this.#element.clientWidth
    const height = Math.round(Math.max(240, Math.min(440, innerHeight * (width > 600 ? 0.4 : 0.32))))
    if (this.#grid.places.length * SQUARE ** 2 > width * height) return null
    this.#grid.positions ??= layout(this.#grid)
    const places = this.#grid.places.map((place) => {
      const { x, y } = this.#grid.positions.get(place.id)
      // The names are above the upper places and below the other ones, and thus not on the lines.
      return { ...place, x: SIDE + x * Math.max(0, width - 2 * SIDE), y: TOP + y * (height - 2 * TOP), nameAt: y >= 0.5 ? 38 : this.#state.isMarked(place.id) ? -38 : -28 }
    })
    const lines = curves(this.#grid.lines, new Map(places.map((place) => [place.id, place])))
    const isSmall = places.length < 40
    return svg('svg', { width, height, role: 'group', 'aria-label': this.#text('title') }, ...lines.map((line) => this.#line(line)),
      ...lines.flatMap((line) => [isSmall && line.isLong && svg('text', { class: 'name', x: line.label[0], y: line.label[1] + 4, 'aria-hidden': 'true' }, line.name),
        ...line.ends.filter((end) => end.id && (isSmall || end.isOpen)).map((end) => this.#switch(end))]),
      ...places.map((place) => place.name === null ? svg('circle', { class: 'point', cx: place.x, cy: place.y, r: 3 }) : this.#place(place, isSmall)))
  }

  #link(id, { classes, words, at }, ...children) {
    const { link, selected } = this.#state
    return svg('a', { href: link(id), class: [...classes, selected === id && 'selected'], 'aria-label': words.filter(Boolean).join(', '), transform: at && `translate(${at})` }, ...children)
  }

  #line({ id, name, path, ...line }) {
    const isOpen = isInterrupted(line)
    return this.#link(id, { classes: ['route', isOpen && 'interrupted'], words: [name, isOpen && this.#text('open')] }, svg('path', { class: 'area', d: path }), svg('path', { d: path }))
  }

  #switch({ id, name, isOpen, at }) {
    const isChanged = this.#state.isChanged(id)
    const words = [name, this.#text(isOpen ? 'open' : 'closed'), isChanged && this.#text('changed')]
    return this.#link(id, { classes: ['switch', isOpen && 'open', isChanged && 'changed'], words, at }, svg('title', {}, words.filter(Boolean).join(', ')),
      svg('circle', { class: 'area', r: 13 }), svg('path', { d: isOpen ? 'M-7-7H7V7H-7ZM-7 7L7-7' : 'M-5-5H5V5H-5Z' }))
  }

  #place({ id, name, x, y, nameAt }, isSmall) {
    const isMarked = this.#state.isMarked(id)
    return this.#link(id, { classes: ['place', isMarked && 'marked'], words: [name, isMarked && this.#text('warning')], at: [x, y] },
      svg('rect', { x: -17, y: -17, width: 34, height: 34, rx: 4 }), svg('rect', { class: 'full', x: -7, y: -7, width: 14, height: 14, rx: 1 }),
      (isSmall || isMarked) && svg('text', { y: nameAt }, name), isMarked && svg('path', { class: 'sign', d: 'M18-31L29-11H7ZM18-24V-18M18-15V-13.5' }))
  }
}

export function start(core) {
  const sheet = new CSSStyleSheet()
  sheet.replaceSync(STYLE)
  document.adoptedStyleSheets.push(sheet)
  return { picture: (element) => new Picture(element, core) }
}
