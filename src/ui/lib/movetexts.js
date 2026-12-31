import { counted, readable } from './names.js'

/** All texts about a move of objects to a different authority, a boundary or the common data. A different language needs only this file. */

const them = (count, one, many) => count === 1 ? one : many
/** The names of some objects, for example "A, B and 3 more" */
export const listOf = (names, most = 3) => names.length <= most + 1 ? names.join(', ') : `${names.slice(0, most).join(', ')} and ${(names.length - most).toLocaleString('en')} more`

export const SELECT = {
  cut: 'Cut for a move',
  clear: 'Clear the selection',
  box: (name) => `Select ${name}`,
  mark: '✂ cut',
  hint: 'To move objects to a different authority, a boundary or the common data, select them with the check boxes.',
  offer: (name) => `Move ${name} with its parts, or select only some parts.`,
  chosen: (count) => `${counted(count, 'object is', 'objects are')} selected:`,
  finding: 'Find the place of the objects',
  notCut: 'The objects are not cut',
  notHere: (names) => `This context does not contain ${listOf(names)}. Select the authority and the scenario time of these objects.`,
  twoPlaces: (places) => `These objects belong to ${places.join(' and ')}. Select only objects that belong to one of them.`,
}

export const CUT = {
  region: 'Objects that are cut',
  title: (count, place) => `${counted(count, 'object is', 'objects are')} cut from ${place}:`,
  target: 'Move to',
  choose: 'Select a target',
  groups: { grid: 'Authorities', boundary: 'Boundaries', common: 'Common data' },
  onlyRead: (name) => `${name} – you can only read it`,
  loading: 'Loading the targets …',
  noTarget: 'There is no other place in this version.',
  here: 'Move here',
  cancel: 'Cancel',
  selectFirst: 'Select a target first.',
  elsewhere: (dataset) => `A move is only possible in the dataset ${dataset}.`,
  back: 'Go back to it',
  reasons: {
    fixed: 'You see a fixed version. Select a branch as the version to move the objects.',
    role: 'You can only read this data. A user with the role "Modeler" can move the objects.',
    study: 'This is a study. A move is only possible in the official data or in test data.',
  },
  keys: 'Ctrl+V opens the preview, and Escape cancels.',
}

export const PLACE = { grid: (name) => name, boundary: (name) => `the boundary ${name}`, common: (name) => `the common data ${name}` }

export const PAGE = {
  title: (name, count) => count > 1 ? `Move ${counted(count, 'object')}` : `Move ${name}`,
  doneTitle: 'Moved',
  nothing: 'No objects are selected for a move. Select objects in the data, and then "Cut for a move".',
  toData: 'Show the data',
  summary: (objects, values) => `${counted(objects, 'object moves', 'objects move')}, with ${counted(values, 'value or link', 'values and links')}.`,
  unchanged: 'Nothing changes before you select "Add to your changes".',
  from: 'From',
  to: 'To',
  times: (times) => !times.length ? 'The move applies to all times.' : times.length === 1 ? 'The move applies to the scenario time' : `The move applies to ${counted(times.length, 'scenario time')}, starting with`,
  allTimes: (count) => count ? `Also move the data of ${counted(count, 'earlier scenario time')}` : 'Also move the data of the earlier scenario times',
  startAgain: 'Remove all of your answers',
  notPossible: 'This move is not possible',
  questions: 'Links that need your decision',
  questionsLead: 'The move cuts these links. Decide what happens to them.',
  noQuestions: 'The move cuts no links. You do not have to decide anything.',
  objects: 'Objects that move',
  selected: 'Your selection',
  withParts: (name) => `Move ${name} with its parts`,
  keep: 'Keep here',
  keepLabel: (name) => `Keep ${name} at its present place`,
  kept: (count) => `${counted(count, 'object stays', 'objects stay')} because you keep ${them(count, 'it', 'them')}:`,
  moveAgain: 'Move it again',
  moveAgainLabel: (name) => `Move ${name} again`,
  data: 'Data that moves',
  dataColumns: ['Data', 'Objects', 'Values and links', 'Remarks'],
  isNew: 'The target has no such data until now. The move makes it.',
  equal: (count) => `${counted(count, 'value is', 'values are')} already at the target.`,
  replaced: (count) => `${counted(count, 'value changes', 'values change')} because of your decisions.`,
  open: 'Links that stay open',
  openLead: 'These links connect objects of two places, and the data of one place cannot use the other one. Correct them later.',
  openNone: 'There are no such links.',
  openTooMany: 'There is no list of these links, because there are too many changes. Save the changes of the commit as a file to examine them.',
  openLimited: 'There is more data that you cannot see. It can also contain such links.',
  openFailed: 'The links that stay open did not load',
  linkColumns: ['Object', 'Property', 'Refers to'],
  linkData: 'Data',
  partOf: (type) => `(its ${type})`,
  broken: 'Links that are already incorrect',
  brokenLead: 'These links refer to objects that do not exist. The move does not change them.',
  effects: 'What you must know',
  results: 'The results of the power flow are out of date after the move. Calculate them again.',
  project: 'This open project changes the same objects. Its next update shows a conflict:',
  notMoved: (data, count) => `${data}: ${counted(count, 'entry', 'entries')} about these objects ${them(count, 'stays', 'stay')} at the old place.`,
  limited: 'There is more data about these objects that you cannot see. Ask a user who can see all of it.',
  importHint: 'If a later import contains the objects at the old place, they come back. Tell the owner of the source system about the move.',
  boundaryHint: 'If you leave a line between two authorities open, nobody can calculate the two grids together. A boundary point closes it.',
  containerHint: 'A node of a boundary belongs to a line of the boundary, and not to a voltage level of a grid. If the table offers no line, first make one in the boundary. Then select it as the replacement. You can also move the substation to the neighbor: the page then makes a boundary point for each of its lines.',
  alsoIn: (data, count, name) => `${data} also contains ${count === 1 ? `the object ${name}` : `${count.toLocaleString('en')} of the objects, for example ${name}`}. The move does not change this.`,
  emptied: (data) => `After the move, ${data} contains nothing, and the place does not have this data any more. You then cannot move the objects back there. Only "Undo the move" brings the data back.`,
  apply: 'Add to your changes',
  cancel: 'Cancel',
  applyHint: 'You can undo this. Other users see the move only after you save your changes.',
  openQuestions: (count) => `${counted(count, 'decision is', 'decisions are')} missing.`,
  problems: 'The move is not possible. The reasons are at the top of the page.',
  calculating: 'Calculating the preview …',
  moving: 'Move the objects',
  changed: 'The data changed after you opened this preview. The preview is now up to date. Examine it again.',
  message: (names, parts, from, to) => `Move ${listOf(names)}${parts > 0 ? ` with ${counted(parts, 'more object')}` : ''} from ${from} to ${to}`,
  done: (count, from, to) => `${counted(count, 'object')} moved from ${from} to ${to}.`,
  doneNext: 'The move is a part of your changes. Other users do not see it now.',
  doneMore: (count) => `and ${count.toLocaleString('en')} more`,
  save: 'See and save the changes',
  undo: 'Undo the move',
  undoOf: (name) => `Undo the move of ${name}`,
  undoSelect: 'Select the move to undo',
  commit: 'Show the commit',
  download: 'Save all changes of this move as a file (RDF Patch)',
  newPlace: 'The objects at their new place',
}

/** The new boundary points of a move */
export const BORDER = {
  title: 'New boundary points',
  lead: 'Each line stays complete. The node at its end goes into the boundary. Each side gets an injection with the power of the last power flow.',
  boundary: 'Boundary for the new points',
  usual: (name) => `${name} (between the two authorities)`,
  select: 'Select a boundary',
  isMissing: 'Select a boundary for the new points. The two authorities have no common one, or they have more than one.',
  missingHint: 'Select a boundary below the questions.',
  nameHint: 'Write the name of the new boundary below the questions.',
  noName: 'Write the name of the new boundary.',
  other: 'Make a new boundary',
  name: 'Name of the new boundary',
  nameHelp: 'The name must be different from all other boundaries, for example https://example.org/north-south.',
  noAddress: 'Write an address without spaces, for example https://example.org/north-south.',
  isTaken: 'A grid or the common data already has this name.',
  container: 'Container of the new points',
  containerHelp: 'A new line is the usual choice. With a copy, the boundary also contains the substation and its voltage level.',
  columns: ['Boundary point', 'Node', 'Boundary', 'New objects'],
  isNew: 'The move also makes this boundary.',
  /** One remark with the points that it is about */
  remark: (note, names) => names.length ? `${note} (${listOf(names)})` : note,
  objects: 'New objects',
  object: 'Object',
  at: 'Boundary point',
  place: 'Place',
  isCopy: 'copy',
  copies: (place) => `Copies for ${place}`,
  copiesLead: 'The target gets these objects with all of their values. The present ones stay at their place.',
}

/** What each kind of a question means. An unknown answer of the service shows its name. */
export const QUESTIONS = {
  TO_STAYING: { title: ({ type }) => type, text: ({ count, from }) => `${them(count, 'This object stays', 'These objects stay')} in ${from}, but objects that move use ${them(count, 'it', 'them')}.`, used: 'Used by' },
  FROM_STAYING: { title: ({ type }) => type, text: ({ count, from, isConnection }) => `${them(count, 'This object stays', 'These objects stay')} in ${from}, but ${them(count, 'it is', 'they are')} ${isConnection ? 'connected to nodes that move' : 'linked to objects that move'}.`, used: 'Connected to' },
  OTHER_PROFILE: { title: ({ type }) => type, text: ({ count, from }) => `${them(count, 'This object belongs', 'These objects belong')} to other data of ${from}, for example to a diagram, and ${them(count, 'describes', 'describe')} objects that move.`, used: 'Describes' },
  SHARED: { title: ({ type }) => type, text: ({ count }) => `The data of a third place also contains ${them(count, 'this object', 'these objects')}. If you move ${them(count, 'it', 'them')}, two places contain ${them(count, 'it', 'them')}.`, used: 'Also in' },
  VALUE: { title: ({ type, property }) => `${type}: ${property}`, text: ({ count, to }) => `${to} already contains ${them(count, 'this object', 'these objects')} with a different value.`, used: '' },
  OLD_BORDER: { title: () => 'Old boundary points', text: ({ count, to }) => `After the move, ${to} is on the two sides of ${them(count, 'this boundary point', 'these boundary points')}. A border is not necessary there.`, used: 'Only necessary for a border' },
  FROM_OTHERS: { title: ({ type }) => type, text: () => 'Other authorities use these objects. After the move, they cannot refer to them any more.', used: 'Uses' },
}
const ANSWERS = {
  USE: ({ to }) => [`Use the same objects of ${to}`, 'This applies only to objects with the same name or with equal values there. For the others, select an object in the table.'],
  // Into a boundary or the common data, only the object itself moves. A container also moves without its other parts.
  MOVE: ({ count, kind, hasParts }) => [`Move ${them(count, 'it', 'them')} also`, `${hasParts && kind !== 'TO_STAYING' ? `${them(count, 'Its', 'Their')} parts also move. ` : ''}This can bring new questions.`],
  OPEN: ({ kind }) => kind === 'FROM_OTHERS' ? ['Move all the same', 'The links of the other authorities stay open.'] : ['Leave the link open', 'You must correct it later.'],
  BORDER: ({ kind, from, to }) => ['Make a boundary point', kind === 'TO_STAYING' ? `This node becomes the border between ${from} and ${to}.` : 'The end of the line at the objects that move becomes the border. A line that already goes to a boundary moves.'],
  COPY: ({ count, to, hasParts }) => [`Make ${them(count, 'a copy', 'copies')} for ${to}`, hasParts ? 'A copy has a new identifier.' : 'A copy has the same identifier.'],
  REMOVE: ({ count }) => [`Remove ${them(count, 'it', 'them')}`, 'The objects in the table go away. The two halves of the line stay, and they stay connected.'],
  KEEP: ({ count }) => [`Keep ${them(count, 'it', 'them')}`, 'Nothing changes at the old border. A power flow of the complete grid can then count the power of an injection two times.'],
  STAY: ({ count, from }) => [`Leave ${them(count, 'it', 'them')} in ${from}`, ''],
  SOURCE: ({ from }) => [`Use the value of ${from}`, ''],
  TARGET: ({ to }) => [`Keep the value of ${to}`, ''],
}
export const answerText = (choice, facts) => ANSWERS[choice]?.(facts) ?? [readable(choice.toLowerCase()), '']
export const DECIDE = {
  all: 'Decision',
  allOf: (count) => `Decision for all ${count.toLocaleString('en')} objects`,
  one: 'Decision',
  oneLabel: (name) => `Decision for ${name}`,
  none: 'Not decided',
  undecided: (count, all) => all > 1 && count > 0 && count < all ? `Not decided: ${count.toLocaleString('en')} of ${all.toLocaleString('en')} objects` : 'Not decided',
  more: (shown, count) => `The table shows only ${shown.toLocaleString('en')} of ${count.toLocaleString('en')} objects. The decision for all objects also applies to the others.`,
  done: '✔ Decided',
  use: ({ name, type, sameName, sameValues, values }) => `Use ${name}${type ? `, ${type}` : ''} (${sameName || sameValues ? [sameName && 'same name', values > 0 && `${sameValues} of ${counted(values, 'value')} equal`].filter(Boolean).join(', ') : 'different name, no equal values'})`,
  useOther: (name) => `Use ${name}`,
  noProposal: 'The target has no object of this type.',
  notSure: 'No object of the target is surely the same. Select an object in the table.',
  search: 'Find a different object',
  searchLabel: (name) => `Find a different object for ${name}`,
  joined: (names) => `The same object also replaces ${names}. After the move, they are one object.`,
  isInside: 'All of its connections move. Usually, it moves also.',
  border: (names, isUsed) => `It goes to ${isUsed ? 'the boundary with the target' : 'a boundary with a different authority'}. ${names.length ? `With it also moves: ${names.join(', ')}.` : ''}`,
  noPoint: 'These lines already go to a boundary, or their two ends move.',
  /** The two ends of a line, for example "North Station – South Station" */
  ends: (names) => names.join(' – '),
  near: (name) => name ? `Boundary point in ${name}` : 'Make a boundary point',
  far: (name) => `Boundary point ${name ? `in ${name}` : 'at the other end'} (the line moves)`,
  busbar: (name) => `At its end${name ? ` in ${name}` : ''} there is a busbar. A boundary point there makes the busbar the border. The other end of the line is possibly better.`,
  shared: (names) => `${names} ${names.includes(',') ? 'have' : 'has'} the same node. The boundary point applies to all of them.`,
  valueOf: (name) => `Value of ${name}`,
}

const OPERATIONS = { READ: 'read', CREATE: 'make', UPDATE: 'change', DELETE: 'delete' }
const words = (list, last = 'or') => list.join(', ').replace(/, ([^,]*)$/, ` ${last} $1`)
/** The reasons why a move is not possible. The function gets the texts of the data, and the readable names. */
export const PROBLEMS = {
  RIGHTS: ({ data, operations }) => `You do not have the right to ${words(operations.map((name) => OPERATIONS[name] ?? name.toLowerCase()))} objects in ${data}. A model administrator can give it to you.`,
  HIDDEN: () => 'There is more data about these objects that you cannot see. A user who can see and change all of it must do this move.',
  SCHEMA: ({ data, names }) => `${data} does not use the same versions of the profiles as the source. These are absent: ${names.join(', ')}.`,
  PROFILE: ({ data, names }) => `${data} cannot contain: ${listOf(names, 12)}.`,
  NO_DATA: ({ names }) => `The target has no data of the profile ${names.join(', ')}. First import a model of this profile.`,
  TIMES: () => 'The target has the same data for more than one scenario time, but the source has different objects or values for these times.',
  USED: ({ names }) => `A boundary or the common data uses ${names.join(', ')}, and it cannot refer to a grid.`,
}
/** Without the names, only the service can tell the reason. */
export const problemText = (kind, facts, text) => PROBLEMS[kind]?.(facts) ?? text
