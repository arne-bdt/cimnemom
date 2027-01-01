import { sourcesOf } from '@cimnemom/cim'
import { compareNames, diagramsQuery, drawGrid, placesQuery } from '@cimnemom/diagrams'
import { MAX_POINTS, symbolFor } from '@cimnemom/drawing'
import { readNames } from './view.js'

/** Which drawing shows an object? The user does not have to know the diagrams of the grid. */

/** What the layout must know about an object: its name and its symbol. */
export const infoFrom = (found, classes, structure) => (id) => {
  const [object, detail] = [found.get(id), structure.detailOf(id)]
  return { name: object?.name ?? '', symbol: object?.type ? symbolFor(classes, object.type, { ...detail, unit: found.get(detail.unitId)?.type }) : 'dot' }
}

// [impl->dsn~ui-find-drawing~1]
/** The substations of an object: its own ones, or for a line the substations at its ends. */
export function substationsOf(structure, object) {
  const all = new Set(structure.substations)
  if (all.has(object)) return [object]
  const ends = (structure.equipment.get(object) ?? []).map((terminal) => structure.substationOf(structure.nodeContainer(terminal.node)))
  return [...new Set([structure.substationOf(object), structure.substationOf(structure.containerOf(object)), ...ends])].filter((id) => all.has(id))
}

/**
 * The diagrams of the data for an object. The one with the fewest parts is the first, because it shows the most details.
 * Without an object, the largest diagram is the first.
 */
export function rankDiagrams(diagramRows, placeRows) {
  const all = diagramRows.filter((row) => row.diagram).map((row) => ({ id: row.diagram.value, name: row.name?.value || 'without a name', count: Number(row.count.value) }))
  const wanted = placeRows && new Set(placeRows.map((row) => row.diagram.value))
  return all.filter(({ id }) => !wanted || wanted.has(id)).sort((a, b) => (wanted ? a.count - b.count : b.count - a.count) || compareNames(a.name, b.name))
}
export async function findDiagrams({ classes, graphs, ask }, object) {
  const many = async (sparql) => (await Promise.all(sourcesOf(classes, graphs, 'Diagram').map((source) => ask(sparql(source))))).flat()
  const [all, places] = await Promise.all([many(diagramsQuery), object ? many((source) => placesQuery(source, object)) : null])
  return rankDiagrams(all, places)
}

/** A drawing that is only on the page. It shows the equipment of some substations. Without a list, it shows all substations without their equipment. */
export async function drawSubstations(context, structure, substations) {
  const wanted = new Set(substations ?? structure.substations)
  const isWanted = (container) => wanted.has(structure.substationOf(container))
  const near = [...structure.equipment].filter(([object, terminals]) => !substations || isWanted(structure.containerOf(object)) || terminals.some(({ node }) => isWanted(structure.nodeContainer(node)))).map(([object]) => object)
  const ids = [...wanted, ...near, ...near.map((object) => structure.detailOf(object).unitId), ...substations ? structure.levels.filter(isWanted) : []].filter(Boolean)
  const found = await readNames(context, [...new Set(ids)])
  const parts = drawGrid(structure, infoFrom(found, context.classes, structure), { substations, isDetailed: Boolean(substations) })
  if (parts.reduce((sum, { points }) => sum + points.length, 0) > MAX_POINTS) return null
  return { title: substations ? substations.map((id) => found.get(id)?.name || 'Substation without a name').join(' and ') : 'Grid', items: parts.map((part, i) => ({ rotation: 0, isPolygon: false, text: '', ...part, id: `part-${i}` })) }
}
