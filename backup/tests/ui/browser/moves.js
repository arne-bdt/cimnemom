import { readFileSync } from 'node:fs'

/** Two authorities for the tests of a move. The substations of the north belong to a region that stays there. */
export const [NORTH, SOUTH] = ['http://example.org/north', 'http://example.org/south']
export const [STATION, SECOND] = ['10000000-0000-4000-8000-000000000001', '10000000-0000-4000-8000-000000000002']
const REGION = '70000000-0000-4000-8000-00000000000'
const region = (number, name) => `<cim:SubGeographicalRegion rdf:ID="_${REGION}${number}"><cim:IdentifiedObject.name>${name}</cim:IdentifiedObject.name></cim:SubGeographicalRegion>`
const inRegion = `<cim:Substation.Region rdf:resource="#_${REGION}1"/>`

/** The files with the equipment of the two authorities */
export function moveGrids() {
  const north = readFileSync(new URL('data/eq.xml', import.meta.url), 'utf8')
  const model = /<md:FullModel[^]*<\/md:FullModel>/.exec(north)[0].replaceAll('11111111-1111-4111-8111-111111111111', '33333333-3333-4333-8333-333333333333').replace(NORTH, SOUTH)
  return [
    north.replace('</cim:Substation>', `${inRegion}</cim:Substation>`).replace('</rdf:RDF>', `${region(1, 'Region North')}
      <cim:Substation rdf:ID="_${SECOND}"><cim:IdentifiedObject.name>North Two</cim:IdentifiedObject.name>${inRegion}</cim:Substation>
      <cim:Substation rdf:ID="_10000000-0000-4000-8000-000000000003"><cim:IdentifiedObject.name>Other</cim:IdentifiedObject.name>${inRegion}</cim:Substation></rdf:RDF>`),
    north.replace(/<md:FullModel[^]*<\/rdf:RDF>/, `${model}${region(2, 'Region South')}</rdf:RDF>`),
  ]
}

export const BORDER = 'http://example.org/border'
const id = (number) => `a0000000-0000-4000-8000-0000000000${String(number).padStart(2, '0')}`
/** A value is a text, and a number is the identifier of a different object. */
const item = (type, number, name, values = {}) => `<cim:${type} rdf:ID="_${id(number)}">${Object.entries({ 'IdentifiedObject.name': name, ...values }).map(([property, value]) => typeof value === 'number' ? `<cim:${property} rdf:resource="#_${id(value)}"/>` : `<cim:${property}>${value}</cim:${property}>`).join('')}</cim:${type}>`
const terminal = (number, equipment, node) => item('Terminal', number, `T${number}`, { 'Terminal.ConductingEquipment': equipment, 'Terminal.ConnectivityNode': node })
const line = (number, name, first, second) => item('Line', number, name) + item('ACLineSegment', number + 1, name, { 'Equipment.EquipmentContainer': number, 'ConductingEquipment.BaseVoltage': 1 }) + terminal(number + 2, number + 1, first) + terminal(number + 3, number + 1, second)
const station = (number, name, region) => item('Substation', number, name, { 'Substation.Region': region }) + item('VoltageLevel', number + 1, `${name} 110`, { 'VoltageLevel.Substation': number, 'VoltageLevel.BaseVoltage': 1 }) + item('ConnectivityNode', number + 2, `Node ${name}`, { 'ConnectivityNode.ConnectivityNodeContainer': number + 1 })
export const [WEST, EAST] = [10, 20].map((number) => ({ id: id(number), node: id(number + 2) }))

/** Two substations of the north with two lines between them, a line to the boundary, and the data of the south. At the end in the west, there is a busbar. */
/** @param isKnown The files of the two authorities name the boundary. Otherwise the user must select it. */
export function borderGrids(isKnown = true) {
  const model = (number, profile, mas, objects) => `<?xml version="1.0" encoding="UTF-8"?>
<rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#" xmlns:cim="http://iec.ch/TC57/CIM100#" xmlns:md="http://iec.ch/TC57/61970-552/ModelDescription/1#">
  <md:FullModel rdf:about="urn:uuid:${id(number)}"><md:Model.created>2026-01-01T00:00:00Z</md:Model.created><md:Model.scenarioTime>2026-01-01T00:30:00Z</md:Model.scenarioTime><md:Model.version>1</md:Model.version>
    <md:Model.modelingAuthoritySet>${mas}</md:Model.modelingAuthoritySet><md:Model.profile>http://iec.ch/TC57/ns/CIM/${profile}/3.0</md:Model.profile>${isKnown && mas !== BORDER ? `<md:Model.DependentOn rdf:resource="urn:uuid:${id(91)}"/>` : ''}</md:FullModel>${objects}</rdf:RDF>`
  const area = (number, name) => item('GeographicalRegion', number, `Country ${name}`) + item('SubGeographicalRegion', number + 1, `Region ${name}`, { 'SubGeographicalRegion.Region': number })
  const injection = (number) => item('EquivalentInjection', number, `Injection ${number}`, { 'ConductingEquipment.BaseVoltage': 1 }) + terminal(number + 1, number, 6)
  return [
    model(91, 'EquipmentBoundary-EU', BORDER, item('BaseVoltage', 1, '110 kV', { 'BaseVoltage.nominalVoltage': '110' }) + item('Line', 5, 'Old border') + item('ConnectivityNode', 6, 'Old border point', { 'ConnectivityNode.ConnectivityNodeContainer': 5 })),
    model(92, 'CoreEquipment-EU', NORTH, area(3, 'North') + station(10, 'West', 4) + station(20, 'East', 4) + item('BusbarSection', 14, 'Busbar West', { 'Equipment.EquipmentContainer': 11 }) + terminal(15, 14, 12)
      + line(30, 'Line One', 12, 22) + line(40, 'Line Two', 12, 22) + line(50, 'Line South', 12, 6) + injection(60)),
    model(93, 'CoreEquipment-EU', SOUTH, area(7, 'South') + station(70, 'South', 8) + line(80, 'Line North', 72, 6) + injection(62)),
  ]
}
