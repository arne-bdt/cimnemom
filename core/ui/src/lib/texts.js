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
  'home.none': 'Start with your first study. Drop the files of your grid here.',
  'home.changed': '{who}, {at, time}',
  'home.unsaved': 'Your unsaved change',
  'home.new': 'New study',
  'home.drop': 'Drop the files of a grid here',
  'home.files': 'CIMXML and RDFS',
  'files.choose': 'Choose files',
  'files.drop': 'Drop the files into this study',
  'files.decide-first': 'Save or discard your unsaved change first. Then import the files.',
  'files.send': 'The files are on their way: {name}',
  'files.read': 'Reading the files',
  'files.applies': 'How long does one file of {profile} apply?',
  'files.unknown': { one: 'No schema describes {names}. The import keeps the values.', other: 'No schema describes {count} properties. The import keeps their values: {names}' },
  'applies.study': 'The complete study',
  'applies.day': 'One day',
  'applies.hour': 'One hour',
  'applies.quarter': 'A quarter hour',
  'applies.moment': 'Exactly its time',
  'form.title': 'Name',
  'form.from': 'From',
  'form.until': 'Until',
  'form.import': 'Import',
  'form.cancel': 'Cancel',

  'time.title': 'Time',
  'time.missing': 'No {profiles}',
  'drawing.title': 'The grid',
  'drawing.substations': { one: '1 substation', other: '{count} substations' },
  'drawing.lines': { one: '1 line', other: '{count} lines' },
  'drawing.open': { one: '1 open', other: '{count} open' },
  'drawing.switch': '{name}, {state}',
  'state.open': 'open',
  'state.closed': 'closed',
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
  'object.empty': { one: 'Show 1 empty property', other: 'Show {count} empty properties' },
  'object.not-empty': 'Hide the empty properties',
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
  'change.schema': 'Schema of {profile}',
  'change.statements': { one: '1 value', other: '{count} values' },
  'change.more': { one: 'and 1 more object', other: 'and {count} more objects' },
  'change.text': 'What did you do, and why?',
  'change.save': 'Save',
  'change.discard': 'Discard',
  'change.saved': 'Saved',
  'change.decide': { one: 'First decide the conflict.', other: 'First decide {count} conflicts.' },
  'change.stopped': 'A required check stops this save.',
  'change.fine': 'The checks found nothing.',

  'finding.title': { one: '1 warning', other: '{count} warnings' },
  'finding.required': 'You cannot save with this',
  'finding.optional': 'You can save with this',
  'finding.unknown': '{check} tells: {code}',
  'check-absent': 'The required check {check} is not available. An administrator can delete this requirement.',
  'check-failed': 'The check {check} did not operate.',

  'conflict.title': { one: 'You and a different person changed the same value', other: 'You and other people changed {count} equal values' },
  'conflict.before': 'Before',
  'conflict.somebody': 'Saved',
  'conflict.mine': 'You',
  'conflict.take': 'Take this value',
  'conflict.keep': 'Keep my value',

  'reason.conflicts': 'Not saved. A different person changed the same value.',
  'reason.required-check': 'Not saved. A required check stops this save.',
  'reason.new-preview': 'Not saved. The grid changed, and a check found something new.',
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

export function text(key, values = {}) {
  const found = en[key]
  if (!found) return key
  return fill(typeof found === 'string' ? found : found[plural.select(values.count)], values)
}

/** The sentence for an error, with the name of the file if there is one. */
export function errorText({ code, values = {} }) {
  const sentence = en[`error.${code}`] ? text(`error.${code}`, values) : text('error.internal')
  return values.file ? `${values.file}: ${sentence}` : sentence
}

/** The sentence for a finding. The component supplies it, and the catalogue contains the two codes of the core. */
export function findingText(check, { code, values }, components) {
  const own = components.find(({ name }) => name === check.split('/')[0])?.texts[LANGUAGE]?.[code]
  return own ? fill(own, values) : en[code] ? text(code, { check, ...values }) : text('finding.unknown', { check, code })
}
