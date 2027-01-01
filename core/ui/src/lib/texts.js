import { valueName } from './names.js'

/** All sentences of the pages. A new language is a second list with the same names. A text with "one" and "other" depends on {count}. */

export const en = {
  'login.title': 'Who are you?',
  'login.none': 'Nobody can log in. The setting login.test contains the names.',
  'header.home': 'All studies',
  'header.dark': 'Dark appearance',
  'header.light': 'Light appearance',
  'header.other': 'Log in as a different person',
  'notice.saved': '{who} saved at {at, time}',
  'notice.close': 'Close',
  'lost.connection': 'No connection to the server. This page tries again.',

  'home.title': 'Studies',
  'home.start': 'See what a change does to the grid before you save it.',
  'home.step-1': 'Drop the files of your grid on this page. They become a study.',
  'home.step-2': 'Change a value: select an object in the drawing or in the list.',
  'home.step-3': 'Look at the effects, and save.',
  'home.changed': '{who}, {at, time}',
  'home.unsaved': 'Your unsaved change',
  'home.new': 'New study',
  'home.drop': 'Drop the files of a grid here',
  'home.files': 'Your grid files (CIMXML) and the schema files (RDFS) from ENTSO-E',
  'files.choose': 'Choose files',
  'files.drop': 'Drop the files into this study',
  'files.send': 'The files are on their way: {name}',
  'files.read': 'Reading the files',
  'files.applies': 'How long does one file apply?',
  'files.help': 'Equipment usually stays the same for the complete study. The states of switches and the power usually change each hour. Your answer applies to all studies.',
  'files.select': 'Select',
  'files.unknown': { one: 'No schema describes {names}. The import keeps the values.', other: 'No schema describes {count} properties. The import keeps their values: {names}' },
  'applies.study': 'The complete study',
  'applies.day': 'One day',
  'applies.hour': 'One hour',
  'applies.quarter': 'A quarter hour',
  'applies.moment': 'Exactly its time',
  'form.title': 'Name',
  'form.from': 'From',
  'form.until': 'Until',
  'form.hour': 'hour',
  'form.import': 'Import',
  'form.cancel': 'Cancel',

  'time.title': 'Time',
  'time.missing': 'No {profiles}',
  'state.changed': 'changed by you',

  'objects.title': 'Objects',
  'objects.search': 'Find by name',
  'objects.found': { one: '1 object', other: '{count} objects' },
  'objects.more-types': { one: '1 more type', other: '{count} more types' },
  'objects.fewer-types': 'Fewer types',
  'objects.more': 'Show more',
  'objects.none': 'No object has this text in its name.',
  'objects.without-name': 'Without a name',

  'object.close': 'Close',
  'object.value': 'Value',
  'object.property': 'Property',
  'object.unit': 'Unit',
  'object.profile': 'Profile',
  'object.was': 'was {value}',
  'object.nothing': 'nothing',
  'object.restore': 'Take back: {property}',
  'object.saved': '{who} saved {value}',
  'object.more': { one: 'Show 1 more property', other: 'Show {count} more properties' },
  'object.fewer': 'Show fewer properties',
  'object.users': 'Used by',
  'object.absent': 'This object is not in the grid at this time.',
  'value.yes': 'yes',
  'value.no': 'no',
  'value.empty': 'not set',

  'history.title': 'History',
  'history.undo': 'Undo: {text}',
  'history.new': 'new',

  'change.title': 'Your unsaved change',
  'change.back': 'Back to the study',
  'change.count': { one: '1 unsaved change', other: '{count} unsaved changes' },
  'change.look': 'Look and save',
  'change.none': 'Nothing is different from the saved study.',
  'change.what': 'What changes',
  'change.after': 'The grid after the save',
  'change.object': 'Object',
  'change.before': 'Before',
  'change.now': 'After',
  'change.new': 'new',
  'change.changed': 'changed',
  'change.deleted': 'deleted',
  'change.schemas': { one: '1 schema', other: '{count} schemas' },
  'change.schema': 'Schema of {profile}',
  'change.statements': { one: '1 value', other: '{count} values' },
  'change.more': { one: 'and 1 more object', other: 'and {count} more objects' },
  'change.text': 'What did you do, and why?',
  'change.save': 'Save',
  'change.discard': 'Discard',
  'change.saved': 'Saved',
  'change.decide': { one: 'First decide the conflict.', other: 'First decide {count} conflicts.' },
  'change.stopped': 'A required check stops this save.',
  'change.examined': 'Examined, and nothing found: {checks}',
  'change.unchecked': 'No check is installed.',

  'finding.title': { one: '1 warning', other: '{count} warnings' },
  'finding.required': 'You cannot save with this',
  'finding.optional': 'You can save with this',
  'finding.show': 'Show this time',
  'finding.unknown': '{check} tells: {code}',
  'check-absent': 'The required check {check} is not available. An administrator can delete this requirement.',
  'check-failed': 'The check {check} did not operate.',

  'conflict.title': { one: 'You and a different person changed the same value', other: 'You and other people changed {count} equal values' },
  'conflict.before': 'Before',
  'conflict.somebody': 'A different person',
  'conflict.mine': 'You',
  'conflict.take': 'Take this value',
  'conflict.keep': 'Keep my value',

  'reason.conflicts': 'Not saved. A different person changed the same value.',
  'reason.required-check': 'Not saved. A required check stops this save.',
  'reason.new-preview': 'Not saved. Look at the present changes and warnings first.',
  'reason.no-changes': 'Not saved. Nothing is different.',
  'reason.busy': 'Not saved. Other people saved at the same time. Try again.',

  'error.no-connection': 'The server does not answer. Try again.',
  'error.not-logged-in': 'Log in first.',
  'error.unknown-person': 'This person cannot log in.',
  'error.not-permitted': 'You have no permission to change {profile}.',
  'error.not-found': 'This does not exist, or it ended.',
  'error.too-large': 'The file is too large.',
  'error.decide-first': 'Decide the conflict before the next edit.',
  'error.outdated-preview': 'The grid changed. Look at the change again.',
  'error.wrong-value': '“{value}” is not possible for {property}.',
  'error.only-one-value': '{property} can have only one value.',
  'error.unsaved-change': 'Save or discard your unsaved change first. Then import the files.',
  'error.reserved-authority': 'The header of the file contains the authority “{authority}”. This name is reserved.',
  'error.wrong-request': 'A value is not correct: {field}',
  'error.unknown-property': 'The schema does not know {property}.',
  'error.no-schema': 'The study has no schema for {profile}. Import the RDFS file with the data.',
  'error.no-time': 'The header of the file contains no time.',
  'error.wrong-time': 'The header of the file contains an incorrect time.',
  'error.outside-the-study': 'The time of the file is outside of the study: {time, time}',
  'error.no-header': 'The file has no header.',
  'error.no-profile': 'The header of the file contains no profile.',
  'error.no-authority': 'The header of the file contains no authority.',
  'error.difference-model': 'The file is a difference model. Import full models.',
  'error.not-xml': 'The file is not correct XML.',
  'error.not-cimxml': 'The file is not CIMXML.',
  'error.not-a-schema': 'The file is not a schema of a profile.',
  'error.internal': 'An error of the program. Its log contains the details.',
}

const LANGUAGE = 'en'
const plural = new Intl.PluralRules(LANGUAGE)
// Engineers use 24 hours. The browser supplies the time zone of the user.
const LOCALE = 'en-GB'
const format = (options) => new Intl.DateTimeFormat(LOCALE, options)
const CLOCK = { hour: '2-digit', minute: '2-digit' }
const DAY = { day: 'numeric', month: 'short', year: 'numeric' }

export const clock = (time) => format(CLOCK).format(new Date(time))
export const day = (time) => format(DAY).format(new Date(time))
/** Only the clock for today, and also the day for other times. */
export const moment = (time, now = new Date()) => day(time) === day(now) ? clock(time) : `${day(time)}, ${clock(time)}`

/** "1 May 2031, 14:00–15:00", and for complete days "1 May 2031" */
export function period(from, until) {
  const last = new Date(new Date(until) - 1)
  if (clock(from) === '00:00' && clock(until) === '00:00') return day(from) === day(last) ? day(from) : `${day(from)} – ${day(last)}`
  return day(from) === day(last) ? `${day(from)}, ${clock(from)}–${clock(until)}` : `${day(from)}, ${clock(from)} – ${day(until)}, ${clock(until)}`
}
/** The name of the time zone at this time, for example "CEST" */
export const zone = (time) => format({ timeZoneName: 'short' }).formatToParts(new Date(time)).find(({ type }) => type === 'timeZoneName').value

/** Put the values into a sentence. "{at, time}" shows a time of UTC in the time zone of the user. */
export function fill(sentence, values) {
  return sentence.replace(/\{([\w-]+)(, time)?\}/g, (all, name, isTime) => values[name] === undefined ? all : isTime ? moment(values[name]) : values[name])
}

/** A sentence is one text, or one for each plural. */
const sentence = (found, values) => fill(typeof found === 'string' ? found : found[plural.select(values.count)], values)

export const text = (key, values = {}) => en[key] ? sentence(en[key], values) : key

/** The values of one property as a text */
export const valuesText = (values) => values.map((value) => valueName(value, text('value.yes'), text('value.no'))).join(', ') || text('object.nothing')

/** The sentence for an error, with the name of the file if there is one. */
export function errorText({ code, values = {} }) {
  const found = text(en[`error.${code}`] ? `error.${code}` : 'error.internal', values)
  return values.file ? `${values.file}: ${found}` : found
}

/** The sentences of a component. The result is undefined if it has none for this code. */
export const textOf = (component) => (code, values = {}) => {
  const found = component?.texts[LANGUAGE]?.[code]
  return found && sentence(found, values)
}
/** The name of a check is "COMPONENT/CHECK", and the texts of its component contain a name for it. */
const ownText = (check, components) => textOf(components.find(({ name }) => name === check.split('/')[0]))

export const checkName = (check, components) => ownText(check, components)(check.split('/')[1]) ?? check

/** The sentence for a finding. The component supplies it, and the catalogue contains the two codes of the core. */
export const findingText = (check, { code, values }, components) => ownText(check, components)(code, values)
  ?? (en[code] ? text(code, { check: checkName(check, components), ...values }) : text('finding.unknown', { check, code }))
