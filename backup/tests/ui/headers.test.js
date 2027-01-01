// @vitest-environment happy-dom
import { deflateRawSync } from 'node:zlib'
import { describe, expect, it } from 'vitest'
import { manyTimes } from '../../src/ui/lib/headers.js'

const schemas = [{ name: 'EQ', versions: ['http://eq/1', 'http://eq/2'] }, { name: 'SSH', versions: ['http://ssh'] }]
const START = '<?xml version="1.0"?>\n<!-- a file --><rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:md="urn:md#" xmlns:dm="urn:dm#" xmlns:cim="urn:cim#" xmlns:dcat="urn:dcat#" xmlns:dct="urn:dct#">\n'
const values = (time, authority, profile) => `<md:Model.scenarioTime>${time}</md:Model.scenarioTime><md:Model.modelingAuthoritySet>${authority}</md:Model.modelingAuthoritySet><md:Model.profile>${profile}</md:Model.profile>`
const full = (time, { authority = 'http://north', profile = 'http://eq/1', data = '' } = {}) => `${START}<md:FullModel rdf:about="urn:uuid:1">${values(time, authority, profile)}</md:FullModel>${data}</rdf:RDF>`
const file = (name, ...parts) => new File(parts, name)
const at = (hour) => `2026-01-01T${hour}:00:00Z`
const all = () => true

/** A small archive. Each entry is a name and a text, and possibly "stored". */
function zip(entries) {
  const [local, central] = [[], []]
  let place = 0
  for (const [name, text, isStored] of entries) {
    const [path, data] = [Buffer.from(name), isStored ? Buffer.from(text) : deflateRawSync(text)]
    const head = Buffer.alloc(30)
    head.writeUInt32LE(0x04034b50, 0)
    head.writeUInt16LE(path.length, 26)
    const item = Buffer.alloc(46)
    item.writeUInt32LE(0x02014b50, 0)
    item.writeUInt16LE(isStored ? 0 : 8, 10)
    item.writeUInt32LE(data.length, 20)
    item.writeUInt16LE(path.length, 28)
    item.writeUInt32LE(place, 42)
    local.push(head, path, data)
    central.push(item, path)
    place += 30 + path.length + data.length
  }
  const end = Buffer.alloc(22)
  end.writeUInt32LE(0x06054b50, 0)
  end.writeUInt32LE(central.reduce((sum, { length }) => sum + length, 0), 12)
  end.writeUInt32LE(place, 16)
  return Buffer.concat([...local, ...central, end])
}

// [utest->dsn~master-data-many-times~1]
describe('the headers of the selected files', () => {
  it('tell the times of the same data, in files and in archives', async () => {
    const archive = zip([['a.xml', full(at('11'))], ['b.xml', full(at('10')), true], ['c.xml', full(at('10'), { authority: 'http://south' })], ['d.txt', full(at('12'))]])
    expect(await manyTimes([file('grid.zip', archive)], schemas, all)).toEqual([{ profile: 'EQ', authority: 'http://north', times: ['2026-01-01T10:00:00.000Z', '2026-01-01T11:00:00.000Z'] }])
    // A different version of the schema is the same profile.
    const files = [file('a.xml', full(at('10'))), file('b.xml', full('2026-01-01T13:00:00+01:00', { profile: 'http://eq/2' }))]
    expect((await manyTimes(files, schemas, all))[0].times).toHaveLength(2)
    expect(await manyTimes(files, schemas, (name) => name !== 'EQ')).toEqual([])
    expect(await manyTimes([files[0], file('c.xml', full(at('10')))], schemas, all)).toEqual([])
  })
  it('can have the newer form, or belong to a difference model', async () => {
    const dataset = `${START}<dcat:Dataset rdf:about="urn:uuid:2"><dcat:startDate>${at('11')}</dcat:startDate><dcat:isVersionOf rdf:resource="http://north"/><dct:conformsTo rdf:resource="http://eq/1"/></dcat:Dataset></rdf:RDF>`
    const difference = `${START}<dm:DifferenceModel rdf:about="urn:uuid:3">${values(at('12'), 'http://north', 'http://eq/1')}<dm:forwardDifferences rdf:parseType="Statements"><cim:A/></dm:forwardDifferences></dm:DifferenceModel></rdf:RDF>`
    expect((await manyTimes([file('a.xml', full(at('10'))), file('b.xml', dataset), file('c.xml', difference)], schemas, all))[0].times).toHaveLength(3)
  })
  it('are the only part of a file that the page reads', async () => {
    let parts = 0
    const stream = () => new ReadableStream({ pull(controller) { controller.enqueue(new TextEncoder().encode(parts++ ? '<cim:A/>'.repeat(1000) : full(at('10')).replace('</rdf:RDF>', ''))); if (parts > 50) controller.close() } }, { highWaterMark: 0 })
    await manyTimes([{ name: 'large.xml', stream }, file('b.xml', full(at('11')))], schemas, all)
    expect(parts).toBeLessThan(10)
  })
  it('give no question if they are not correct', async () => {
    const files = [file('a.xml', full(at('10'))), file('b.xml', 'no XML'), file('c.xml', `${START}<cim:A/></rdf:RDF>`), file('d.zip', 'no archive'), file('e.xml', full('yesterday')), file('f.xml', full(at('11'), { profile: 'http://other' })), file('g.xml', `${START}<md:FullModel>`)]
    expect(await manyTimes(files, schemas, all)).toEqual([])
  })
})
