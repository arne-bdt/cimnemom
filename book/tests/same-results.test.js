import { expect, it } from 'vitest'
import { sameRows } from './jena/same-results.js'

const XSD = 'http://www.w3.org/2001/XMLSchema#'
const number = (value, type = 'decimal') => ({ type: 'Literal', value, datatype: XSD + type })
const node = (value) => ({ type: 'BlankNode', value })
const iri = (value) => ({ type: 'NamedNode', value })

it.each([
  ['a different sequence without ORDER BY', [[iri('a')], [iri('b')]], [[iri('b')], [iri('a')]], false, true],
  ['a different sequence with ORDER BY', [[iri('a')], [iri('b')]], [[iri('b')], [iri('a')]], true, false],
  ['a missing row', [[iri('a')]], [], false, false],
  ['a row that occurs two times', [[iri('a')], [iri('a')], [iri('b')]], [[iri('a')], [iri('b')], [iri('b')]], false, false],
  ['an empty cell', [[null]], [[iri('a')]], false, false],
  ['two text forms of a float', [[number('2.5006E3', 'float')]], [[number('2500.6', 'float')]], false, true],
  ['a different number of digits', [[number('3.3333333333333335')]], [[number('3.333333333333333333333333')]], false, true],
  ['a float with the rounding of single precision', [[number('207.553062', 'float')]], [[number('207.55316', 'float')]], false, true],
  ['a small difference of two large floats', [[number('0.02', 'float')]], [[number('0.019989', 'float')]], false, true],
  ['different floats', [[number('207.553', 'float')]], [[number('207.554', 'float')]], false, false],
  ['decimals with the rounding of a float', [[number('207.553062')]], [[number('207.55316')]], false, false],
  ['different numbers', [[number('3.3333')]], [[number('3.3334')]], false, false],
  ['two large integers', [[number('1000000000', 'integer')]], [[number('1000000001', 'integer')]], false, false],
  ['two integers with more digits than a number of JavaScript', [[number('9007199254740992', 'integer')]], [[number('9007199254740993', 'integer')]], false, false],
  ['two text forms of an integer', [[number('+007', 'integer')]], [[number('7', 'integer')]], false, true],
  ['infinity and a number', [[number('INF', 'double')]], [[number('1', 'double')]], false, false],
  ['infinity and minus infinity', [[number('INF', 'double')]], [[number('-INF', 'double')]], false, false],
  ['two times minus infinity', [[number('-INF', 'float')]], [[number('-INF', 'float')]], false, true],
  ['two times NaN', [[number('NaN', 'double')]], [[number('NaN', 'double')]], false, true],
  ['NaN and a number', [[number('NaN', 'double')]], [[number('0', 'double')]], false, false],
  ['different types of numbers', [[number('1', 'integer')]], [[number('1')]], false, false],
  ['different names of blank nodes', [[node('x'), node('y')], [node('y'), node('x')]], [[node('1'), node('2')], [node('2'), node('1')]], false, true],
  ['different structures of blank nodes', [[node('x'), node('x')]], [[node('1'), node('2')]], false, false],
])('compares %s', (_, a, b, ordered, expected) => {
  expect(sameRows(a, b, ordered)).toBe(expected)
})
