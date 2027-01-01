/** The headers of CIMXML files, which the page reads before the import. */

const XML = /\.xml$/i
const ZIP = /\.(zip|cimx)$/i
/** The first element in rdf:RDF. In a file of the standard, it is the header. */
const FIRST = /<([\w.-]+:)?RDF\b[^>]*>(?:\s|<!--[\s\S]*?-->)*<([\w.-]+:)?([\w.-]+)[\s>]/
const HEADERS = ['FullModel', 'DifferenceModel', 'Dataset']

// [impl->dsn~master-data-many-times~1]
/** Read a file only until the end of its header. The data of a difference model comes before the end, thus the reading stops there. */
async function readHeader(stream) {
  const reader = stream.pipeThrough(new TextDecoderStream()).getReader()
  let [text, end] = ['', null]
  try {
    for (let part = await reader.read(); !part.done; part = await reader.read()) {
      text += part.value
      const [, , prefix = '', name] = FIRST.exec(text) ?? []
      if (name && !HEADERS.includes(name)) return null
      end ??= name ? new RegExp(`</${prefix}${name}\\s*>|<(?:[\\w.-]+:)?(?:forwardDifferences|reverseDifferences|preconditions)\\b`) : null
      const found = end?.exec(text)
      if (found) return headerOf(`${text.slice(0, found.index)}</${prefix}${name}></${FIRST.exec(text)[1] ?? ''}RDF>`)
    }
    return null
  } finally {
    reader.cancel().catch(() => {})
  }
}
/** Both forms of the header: the older one of a model and the newer one of a dataset */
function headerOf(xml) {
  const root = new DOMParser().parseFromString(xml, 'application/xml').documentElement
  const values = (...names) => [...root.firstElementChild?.children ?? []].filter(({ localName }) => names.includes(localName))
    .map((item) => [...item.attributes].find(({ name }) => /(^|:)resource$/.test(name))?.value ?? item.textContent.trim())
  return { profiles: values('Model.profile', 'conformsTo'), authority: values('Model.modelingAuthoritySet', 'isVersionOf')[0] ?? '', time: values('Model.scenarioTime', 'startDate')[0] ?? '' }
}

/** The files in an archive, from the directory at its end. The largest archives have a different directory, and the page then knows nothing about them. */
async function* entriesOf(file) {
  // The directory has an end of 22 bytes and a comment of at most 65535 bytes. This is the format.
  const tail = new DataView(await file.slice(-65557).arrayBuffer())
  let end = tail.byteLength - 22
  while (end >= 0 && tail.getUint32(end, true) !== 0x06054b50) end--
  if (end < 0) return
  const [size, start] = [tail.getUint32(end + 12, true), tail.getUint32(end + 16, true)]
  const list = new DataView(await file.slice(start, start + size).arrayBuffer())
  for (let at = 0; at + 46 <= list.byteLength && list.getUint32(at, true) === 0x02014b50;) {
    const [method, packed, name, more, comment, place] = [list.getUint16(at + 10, true), list.getUint32(at + 20, true), list.getUint16(at + 28, true), list.getUint16(at + 30, true), list.getUint16(at + 32, true), list.getUint32(at + 42, true)]
    if (XML.test(new TextDecoder().decode(new Uint8Array(list.buffer, at + 46, name)))) {
      const local = new DataView(await file.slice(place, place + 30).arrayBuffer())
      const from = place + 30 + local.getUint16(26, true) + local.getUint16(28, true)
      const content = file.slice(from, from + packed).stream()
      if (method === 0) yield content
      if (method === 8) yield content.pipeThrough(new DecompressionStream('deflate-raw'))
    }
    at += 46 + name + more + comment
  }
}

/** The known headers. An incorrect file is a problem for the server, which tells it. */
async function headersOf(files) {
  const headers = []
  for (const file of files) {
    try {
      if (ZIP.test(file.name)) for await (const stream of entriesOf(file)) headers.push(await readHeader(stream))
      else headers.push(await readHeader(file.stream()))
    } catch { /* The server examines the file. */ }
  }
  return headers.filter(Boolean)
}

/**
 * The files for more than one time of the same data, for which only the newest version becomes valid.
 * @param schemas      the schemas of the dataset, with the IRIs of their versions
 * @param isOneVersion tells if the data of a profile has no time
 * @returns a list of { profile, authority, times }, with the times from old to new
 */
export async function manyTimes(files, schemas, isOneVersion) {
  if (files.length < 2 && !files.some(({ name }) => ZIP.test(name))) return []
  const names = new Map(schemas.flatMap(({ name, versions }) => versions.map((iri) => [iri, name])))
  const groups = new Map()
  for (const { profiles, authority, time } of await headersOf(files)) {
    const profile = profiles.map((iri) => names.get(iri)).find(Boolean)
    if (!profile || !authority || Number.isNaN(Date.parse(time)) || !isOneVersion(profile)) continue
    const key = JSON.stringify([profile, authority])
    if (!groups.has(key)) groups.set(key, { profile, authority, times: new Set() })
    groups.get(key).times.add(new Date(time).toISOString())
  }
  return [...groups.values()].filter(({ times }) => times.size > 1).map((item) => ({ ...item, times: [...item.times].sort() }))
}
