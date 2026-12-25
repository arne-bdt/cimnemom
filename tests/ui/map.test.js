import { spawnSync } from 'node:child_process'
import { existsSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs'
import { tmpdir } from 'node:os'
import { delimiter, join } from 'node:path'
import { fileURLToPath } from 'node:url'
import { afterAll, describe, expect, it } from 'vitest'
import { cameraOf, hasBackground, plainLayers } from '../../src/ui/lib/background.js'
import { project } from '../../src/ui/lib/picture.js'

// [utest->dsn~map-background~1]
describe('the background of the map', () => {
  it('has the same position and size as the drawing', () => {
    const [x, y] = project([10, 50])
    const { center, zoom } = cameraOf({ x: x - 4, y: y - 3, width: 8, height: 6 }, 0.01)
    expect(center[0]).toBeCloseTo(10)
    expect(center[1]).toBeCloseTo(50)
    // At the zoom level 0, the world has 512 points.
    expect(360 / (512 * 2 ** zoom)).toBeCloseTo(0.01)
  })
  it('is not visible if the drawing is larger than the world', () => {
    expect(cameraOf({ x: -200, y: -190, width: 400, height: 380 }, 1)).toBeNull()
    expect(cameraOf({ x: 0, y: 0, width: 1, height: 1 }, 0)).toBeNull()
  })
  it('needs no images and no data with a different license', () => {
    const layers = [{ id: 'landcover', 'source-layer': 'landcover' }, { id: 'pois', layout: { 'icon-image': 'x' } }, { id: 'places_locality', layout: { 'icon-image': 'x', 'icon-size': 1, 'text-field': 'name' } }, { id: 'water', 'source-layer': 'water' }]
    expect(plainLayers(layers)).toEqual([{ id: 'places_locality', layout: { 'text-field': 'name' } }, layers[3]])
  })
  it('is optional', async () => {
    const answers = [async () => ({ ok: true }), async () => ({ ok: false }), async () => { throw new TypeError('network') }]
    expect(await Promise.all(answers.map((answer) => hasBackground(answer)))).toEqual([true, false, false])
  })
})

// The script operates in a container with Linux. Windows has no shell for it.
// [utest->dsn~map-update~1]
describe.skipIf(process.platform === 'win32')('the update of the map', () => {
  const folder = mkdtempSync(join(tmpdir(), 'cimnemom-map-'))
  afterAll(() => rmSync(folder, { recursive: true }))
  const map = join(folder, 'map.pmtiles')
  const program = (name, text) => writeFileSync(join(folder, name), `#!/bin/sh\n${text}\n`, { mode: 0o755 })
  program('wget', `echo '[{"key":"20260102.pmtiles","size":1},{"key":"20251231.pmtiles","size":1}]'`)
  const update = (pmtiles, settings = {}) => {
    program('pmtiles', pmtiles)
    return spawnSync('sh', [fileURLToPath(new URL('../../src/map/update.sh', import.meta.url))], { encoding: 'utf8', env: { PATH: folder + delimiter + process.env.PATH, MAP_DIRECTORY: folder, MAP_AREA: '9,49,12,51', ...settings } })
  }
  const WRITE = '[ "$1" = verify ] || echo "$@" > "$3"'

  it('gets only the selected area from the newest build', () => {
    expect(update(WRITE).status).toBe(0)
    expect(readFileSync(map, 'utf8')).toBe(`extract https://build.protomaps.com/20260102.pmtiles ${map}.new --bbox=9,49,12,51 --maxzoom=10\n`)
  })
  it('keeps the old map after a failure', () => {
    const before = readFileSync(map, 'utf8')
    for (const text of ['echo part > "$3"; exit 1', '[ "$1" != verify ] && echo wrong > "$3"']) {
      expect(update(text)).toMatchObject({ status: 1, stderr: expect.stringContaining('The old map did not change.') })
      expect([readFileSync(map, 'utf8'), existsSync(`${map}.new`)]).toEqual([before, false])
    }
  })
  it('rejects an incorrect area or zoom level before the download', () => {
    for (const settings of [{ MAP_AREA: '' }, { MAP_AREA: '1,2,3' }, { MAP_AREA: '1,2,3,4 --x' }, { MAP_ZOOM: '16' }]) expect(update(WRITE, settings).status, JSON.stringify(settings)).toBe(1)
  })
})
