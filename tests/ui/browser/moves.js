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
