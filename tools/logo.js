import { writeFileSync } from 'node:fs'
import { fileURLToPath } from 'node:url'

/**
 * Draws the logo of cimnemom. The name is spoken like "cinnamon".
 * Three cinnamon buns are the coils of three phases in a star connection, and also a small RDF graph.
 * Start "node tools/logo.js" after a change. It writes all files.
 */
// Each color is visible on a white and on a black page.
const COLORS = { dough: '#f0bd78', crust: '#b8692c', spice: '#7a3b14', node: '#4589ff' }
const CENTER = [32, 35.6]
const BUNS = [[32, 15.5], [14.6, 45.6], [49.4, 45.6]]

const show = (...numbers) => numbers.map((number) => Number(number.toFixed(2))).join(' ')
const circle = ([x, y], radius, more) => `<circle cx="${show(x)}" cy="${show(y)}" r="${show(radius)}" ${more}/>`
const bun = (center, radius, crust) => circle(center, radius, `fill="${COLORS.dough}" stroke="${COLORS.crust}" stroke-width="${crust}"`)
const line = (path, color, width) => `<path d="${path}" fill="none" stroke="${color}" stroke-width="${width}" stroke-linecap="round"/>`

/** A spiral from the middle to a point on the circle. It has eight curves for each turn. */
function spiral([x, y], radius, turns, end) {
  const count = Math.round(turns * 8), step = 2 * Math.PI / 8, start = radius * 0.06, growth = (radius - start) / count
  const at = (index) => {
    const angle = end - (count - index) * step, r = start + growth * index
    const [cos, sin] = [Math.cos(angle), Math.sin(angle)]
    // The point, and a third of the way that the curve makes there
    return { point: [x + r * cos, y + r * sin], move: [(growth * cos - r * step * sin) / 3, (growth * sin + r * step * cos) / 3] }
  }
  let path = `M${show(...at(0).point)}`
  for (let index = 0; index < count; index++) {
    const [a, b] = [at(index), at(index + 1)]
    path += `C${show(a.point[0] + a.move[0], a.point[1] + a.move[1], b.point[0] - b.move[0], b.point[1] - b.move[1], ...b.point)}`
  }
  return path
}

const image = (content, title) => `<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 64 64" role="img" aria-label="${title}">\n${content.map((part) => `  ${part}\n`).join('')}</svg>\n`

function logo() {
  const [radius, size] = [9.6, 12.8]
  const arms = BUNS.map((center) => {
    const [dx, dy] = [CENTER[0] - center[0], CENTER[1] - center[1]]
    const distance = Math.hypot(dx, dy)
    // At this angle, the end of the spiral points to the center of the logo.
    const angle = Math.atan2(dy, dx) - Math.acos(radius / distance)
    const end = [center[0] + radius * Math.cos(angle), center[1] + radius * Math.sin(angle)]
    const part = Math.sqrt(size ** 2 - radius ** 2) / Math.sqrt(distance ** 2 - radius ** 2)
    const rim = end.map((value, index) => value + part * (CENTER[index] - value))
    return { center, line: `M${show(...end)}L${show(...CENTER)}`, swirl: `${spiral(center, radius, 1.875, angle)}L${show(...rim)}` }
  })
  return image([
    ...arms.map((arm) => bun(arm.center, size, 1.7)),
    ...arms.map((arm) => line(arm.line, COLORS.crust, 2.9)),
    ...arms.map((arm) => line(arm.swirl, COLORS.spice, 2.9)),
    circle(CENTER, 4.1, `fill="${COLORS.node}"`),
  ], 'cimnemom')
}

/** The logo is not clear with 16 pixels. Thus the icon of the browser is one bun. */
const icon = () => image([bun([32, 32], 28, 5), line(spiral([32, 32], 19, 1.5, 0.6), COLORS.spice, 6.5)], 'cimnemom')

export const files = () => ['src/ui/public', 'src/book/public'].flatMap((folder) => [[`${folder}/logo.svg`, logo()], [`${folder}/icon.svg`, icon()]])

if (process.argv[1] === fileURLToPath(import.meta.url)) for (const [name, text] of files()) writeFileSync(new URL(`../${name}`, import.meta.url), text)
