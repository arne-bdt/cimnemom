import { layers, namedFlavor } from '@protomaps/basemaps'
import { Map as Background, addProtocol, setWorkerUrl } from 'maplibre-gl'
import worker from 'maplibre-gl/dist/maplibre-gl-worker.mjs?worker&url'
import { Protocol } from 'pmtiles'
import { plainLayers } from './background.js'

/** This file loads only if there is a map, because the library is large. */
setWorkerUrl(worker)
addProtocol('pmtiles', new Protocol().tile)

const language = () => navigator.language.split('-')[0]
/** Without the address of "glyphs", the library uses the fonts of the computer. */
const styleOf = (file, isDark) => {
  const colors = namedFlavor(isDark ? 'black' : 'white')
  return { version: 8, sources: { map: { type: 'vector', url: `pmtiles://${file}` } }, layers: plainLayers(layers('map', colors, { lang: language() })) }
}

export function makeBackground(container, { file, isDark, camera }) {
  const map = new Background({ container, style: styleOf(file, isDark), ...camera, interactive: false, attributionControl: false, fadeDuration: 0, minZoom: -2 })
  return { map, paint: (dark) => map.setStyle(styleOf(file, dark)) }
}
