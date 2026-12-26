import { localName } from '@cimnemom/cim'

/** Names that a person can read, made from the names in the schemas. The program contains no translations. */

const lastPart = (name) => name.slice(name.lastIndexOf('.') + 1)

// [impl->dsn~ui-terms~1]
/** "ACLineSegment" becomes "AC line segment", and "Equipment.normallyInService" becomes "Normally in service". Symbols such as "r" and "bch" stay. */
export function readable(iri) {
  const name = lastPart(localName(iri))
  if (/^mRID$/.test(name)) return name
  const words = name.replace(/([a-z\d])([A-Z])/g, '$1 $2').replace(/([A-Z]+)([A-Z][a-z])/g, '$1 $2').split(/[ _]+/).filter(Boolean)
    .map((word) => /^[A-Z][a-z]/.test(word) ? word.toLowerCase() : word)
  if (!words.length) return name
  const [first, ...rest] = words
  return [/^[A-Z]/.test(name) || /^[a-z]{2,}$/.test(first) && (first.length > 2 || rest.length) && /[aeiou]/.test(first) ? first[0].toUpperCase() + first.slice(1) : first, ...rest].join(' ')
}

/** A number with its noun, for example "1 object" and "1,225 objects". */
export const counted = (count, one, many = `${one}s`) => `${count.toLocaleString('en')} ${count === 1 ? one : many}`

/** The value of an enumeration without the name of the enumeration. */
export const choiceName = (iri) => lastPart(localName(iri))

/**
 * The names of properties that are together on one page. If two of them would have the same name, both also show their class.
 * @param mode "cim" shows the names of the schema
 */
export function namesOfProperties(iris, mode = 'readable') {
  if (mode === 'cim') return new Map(iris.map((iri) => [iri, localName(iri)]))
  const names = iris.map((iri) => [iri, readable(iri)])
  return new Map(names.map(([iri, name]) => {
    const owner = localName(iri).split('.').slice(0, -1).join('.')
    return [iri, owner && names.some(([other, text]) => other !== iri && text === name) ? `${name} (${readable(owner)})` : name]
  }))
}

/** The state variables of CIM have names such as "SvStatus". */
const kindName = (type) => readable(localName(type).replace(/^Sv(?=[A-Z])/, ''))
/** A name for an object without a name. It uses the object to which it refers. */
export const nameFrom = (type, target) => `${kindName(type)} of ${target}`
