import { crc32, inflateRawSync } from 'node:zlib'

const EQ = 'http://iec.ch/TC57/ns/CIM/CoreEquipment-EU/3.0'
const PROFILES = { EQ, SSH: 'http://iec.ch/TC57/ns/CIM/SteadyStateHypothesis-EU/3.0', TP: 'http://iec.ch/TC57/ns/CIM/Topology-EU/3.0' }

/** One file of an archive. The list at the end of the archive contains the position of each file. */
export function unzip(archive, part) {
  let entry = archive.indexOf('PK\x01\x02', 0, 'latin1')
  for (; entry >= 0; entry = archive.indexOf('PK\x01\x02', entry + 1, 'latin1')) {
    if (archive.toString('latin1', entry + 46, entry + 46 + archive.readUInt16LE(entry + 28)).includes(part)) break
  }
  const [size, at] = [archive.readUInt32LE(entry + 20), archive.readUInt32LE(entry + 42)]
  const content = at + 30 + archive.readUInt16LE(at + 26) + archive.readUInt16LE(at + 28)
  return inflateRawSync(archive.subarray(content, content + size)).toString()
}

/** A ZIP archive without compression. */
export function zipOf(files) {
  const [entries, list] = [[], []]
  let offset = 0
  for (const { name, text } of files) {
    const [content, facts, place] = [Buffer.from(text), Buffer.alloc(26), Buffer.alloc(14)]
    facts.writeUInt16LE(20, 0)
    facts.writeUInt32LE(crc32(content), 10)
    facts.writeUInt32LE(content.length, 14)
    facts.writeUInt32LE(content.length, 18)
    facts.writeUInt16LE(name.length, 22)
    place.writeUInt32LE(offset, 10)
    entries.push(Buffer.from('PK\x03\x04'), facts, Buffer.from(name), content)
    list.push(Buffer.from('PK\x01\x02\x14\x00'), facts, place, Buffer.from(name))
    offset += 30 + name.length + content.length
  }
  const end = Buffer.alloc(22)
  end.write('PK\x05\x06', 'latin1')
  end.writeUInt16LE(files.length, 8)
  end.writeUInt16LE(files.length, 10)
  end.writeUInt32LE(Buffer.concat(list).length, 12)
  end.writeUInt32LE(offset, 16)
  return Buffer.concat([...entries, ...list, end])
}

/** A small CIMXML file with a complete header. The result also has its identifier. */
export function modelOf({ authority, profile, time, created = time, version = 1, needs = [], id = crypto.randomUUID() }) {
  const named = needs.map((other) => `<md:Model.DependentOn rdf:resource="urn:uuid:${other}"/>`).join('')
  return { id, name: `${authority}_${profile}_${time.replace(/\W/g, '')}_${version}.xml`, text: `<?xml version="1.0" encoding="UTF-8"?>
<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#">
<md:FullModel rdf:about="urn:uuid:${id}"><md:Model.modelingAuthoritySet>http://${authority}.example/plan</md:Model.modelingAuthoritySet><md:Model.profile>${PROFILES[profile]}</md:Model.profile>
<md:Model.scenarioTime>${time}</md:Model.scenarioTime><md:Model.created>${created}</md:Model.created><md:Model.version>${version}</md:Model.version>${named}</md:FullModel></rdf:RDF>` }
}
/** SSH and TP for one hour */
export const hourOf = (authority, time, equipment, more = {}) => ['SSH', 'TP'].map((profile) => modelOf({ authority, profile, time, needs: [equipment], ...more }))
