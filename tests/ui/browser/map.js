/**
 * Make a small map file in the format PMTiles. It contains one tile for the complete world, with one area of land.
 * The repository thus contains no data of OpenStreetMap.
 */
const varint = (value) => { const bytes = []; while (value > 127) { bytes.push(value % 128 + 128); value = Math.floor(value / 128) } return [...bytes, value] }
const field = (number, content) => typeof content === 'number' ? [...varint(number * 8), ...varint(content)] : [...varint(number * 8 + 2), ...varint(content.length), ...content]
const text = (value) => [...Buffer.from(value)]

export function smallMap() {
  // A square from the point (0, 0) to (4096, 4096): move, three lines, close.
  const zigzag = (value) => value < 0 ? -value * 2 - 1 : value * 2
  const geometry = [9, 0, 0, 26, zigzag(4096), 0, 0, zigzag(4096), zigzag(-4096), 0, 15].flatMap(varint)
  const feature = [...field(2, [0, 0]), ...field(3, 3), ...field(4, geometry)]
  const tile = field(3, [...field(15, 2), ...field(1, text('earth')), ...field(2, feature), ...field(3, text('kind')), ...field(4, field(1, text('earth'))), ...field(5, 4096)])
  const metadata = text('{"vector_layers":[{"id":"earth","fields":{}}]}')
  // One entry: the tile 0, one time, with its length, at the start of the data.
  const directory = [1, 0, 1, ...varint(tile.length), 1]
  const header = Buffer.alloc(127)
  header.write('PMTiles')
  header[7] = 3
  const parts = [directory, metadata, [], tile]
  let at = header.length
  parts.forEach((part, i) => { header.writeBigUInt64LE(BigInt(at), 8 + i * 16); header.writeBigUInt64LE(BigInt(part.length), 16 + i * 16); at += part.length })
  for (const offset of [72, 80, 88]) header.writeBigUInt64LE(1n, offset)
  // Clustered, without compression, vector tiles, only the zoom level 0.
  header.set([1, 1, 1, 1, 0, 0], 96)
  for (const [offset, degrees] of [[102, -180], [106, -85], [110, 180], [114, 85]]) header.writeInt32LE(degrees * 1e7, offset)
  return Buffer.concat([header, ...parts.map((part) => Buffer.from(part))])
}

/** Answer the requests for the map in the same way as the service. */
export async function supplyMap(page) {
  const map = smallMap()
  await page.route('**/map.pmtiles', (route) => {
    const range = /bytes=(\d+)-(\d+)/.exec(route.request().headers().range ?? '')
    const headers = { ETag: '"1"', 'Content-Type': 'application/octet-stream' }
    if (!range) return route.fulfill({ status: 200, headers, body: route.request().method() === 'HEAD' ? '' : map })
    const [first, last] = [Number(range[1]), Math.min(Number(range[2]), map.length - 1)]
    return route.fulfill({ status: 206, headers: { ...headers, 'Content-Range': `bytes ${first}-${last}/${map.length}` }, body: map.subarray(first, last + 1) })
  })
}
