import { latitudeOf } from './picture.js'

/** The background of the map. It comes from one file of our own service. */

export const MAP_FILE = '/map.pmtiles'
/** The number of points for the complete world at the zoom level 0. */
const WORLD = 512

// [impl->dsn~map-background~1]
/**
 * The position of the background for the visible area of a drawing. Both use the Mercator projection.
 * The result is null if the area is higher than the world. The library would then move the background.
 */
export function cameraOf({ x, y, width, height }, unit) {
  if (!(unit > 0) || y < -180 || y + height > 180) return null
  return { center: [x + width / 2, latitudeOf(y + height / 2)], zoom: Math.log2(360 / (WORLD * unit)) }
}

/** The land cover comes from a different source with its own license. The background thus omits it. */
const OMITTED = new Set(['landcover'])
/** The layers without symbols, because their images come from a different server. A layer with a name keeps its text. */
export const plainLayers = (layers) => layers.filter((layer) => !OMITTED.has(layer['source-layer']) && !(layer.layout?.['icon-image'] && !['places_locality'].includes(layer.id)))
  .map((layer) => { if (!layer.layout?.['icon-image']) return layer
    const layout = Object.fromEntries(Object.entries(layer.layout).filter(([name]) => !name.startsWith('icon-')))
    return { ...layer, layout } })

/** Is there a map file? Without it, the map shows the lines for the degrees. */
export async function hasBackground(fetcher = fetch) {
  try {
    return (await fetcher(MAP_FILE, { method: 'HEAD' })).ok
  } catch { return false }
}
