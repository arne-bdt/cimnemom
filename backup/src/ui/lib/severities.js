import { localName } from '@cimnemom/cim'
import { counted } from './names.js'

/** The severities of single rules. A rule is one shape in the sets of shapes. */

// [impl->dsn~ui-severities~1]
const TEXTS = { VIOLATION: 'Violation', WARNING: 'Warning', INFO: 'Info', OFF: 'Off' }
const LEVELS = Object.keys(TEXTS)
/** The value for "no own severity" */
export const PUBLISHED = ''
/** All choices of a field. The first one deletes the own severity. */
export const CHOICES = [[PUBLISHED, 'As published'], ...Object.entries(TEXTS)]
/** The text for a value of the service, for example "WARNING", or for the name of a severity in SHACL, for example "Warning". */
export const severityText = (severity) => TEXTS[severity] ?? severity
/** The class for the color. The text always tells the same. */
export const severityKind = (severity) => ({ VIOLATION: 'missing', WARNING: 'outdated', INFO: 'edited' })[severity] ?? 'quiet'
export const levelOf = (severity) => LEVELS.includes(severity) ? LEVELS.indexOf(severity) : LEVELS.length
export const MAX_REASON = 200
/** The maximum for all rule sets of a dataset. The service rejects more. */
const MAX_ENTRIES = 2000
export function problemOfSeverities(ruleSets) {
  const count = ruleSets.reduce((sum, rule) => sum + rule.severities.length, 0)
  return count > MAX_ENTRIES ? `All rule sets together can have ${MAX_ENTRIES.toLocaleString('en')} own severities, and these are ${count.toLocaleString('en')}. It is possibly better to remove a set of shapes from the rule set.` : ''
}

/** Set one severity for many rules. An entry that stays the same keeps its reason, its person and its time. */
export function withSeverity(entries, shapes, severity, reason) {
  const wanted = new Set(shapes)
  const kept = entries.filter((entry) => !wanted.has(entry.shape))
  return severity === PUBLISHED ? kept : [...kept, ...[...wanted].map((shape) => ({ shape, severity, reason: reason.trim() }))]
}
/** The number of rules whose entry is new, different or deleted. */
export function changedRules(before, after) {
  const old = new Map(before.map((entry) => [entry.shape, entry]))
  const now = new Map(after.map((entry) => [entry.shape, entry]))
  const isSame = (one, other) => one && other && one.severity === other.severity && (one.reason ?? null) === (other.reason ?? null)
  return [...new Set([...old.keys(), ...now.keys()])].filter((shape) => !isSame(old.get(shape), now.get(shape)))
}
/** The message of the commit. The history shows it, thus it names a single rule. */
export function messageOf(shapes, name) {
  return `Change the severity of ${shapes.length === 1 ? localName(shapes[0]) : counted(shapes.length, 'rule')} in ${name}`
}
/** An entry that a person wrote with SPARQL Update can have no reason. */
export const reasonText = (entry) => entry.reason || 'No reason'
