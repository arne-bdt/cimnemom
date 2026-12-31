import { SERIES_PROFILE } from './seriesnames.js'

/** All pages of the web interface. This table is the only location that lists them. */

const BOOK = 'https://arne-bdt.github.io/cimnemom/'

/**
 *   page     the file in the directory "pages"
 *   title    the name in the menu and in the settings
 *   area     the entry of the menu, if it is a different page
 *   isFree   the page operates without the data of a version, for example while a branch is not loaded
 *   isGlobal the page also operates without a dataset
 *   key      if one of these parts of the selection changes, the page starts again. Its inputs belong to one object only.
 *   reload   the name for the automatic reload. Without it, the page never reloads itself, because the user enters data there.
 *   rights   the menu shows the page only to a user with one of these rights. The address operates for all users.
 *   profile  the menu shows the page only if the dataset contains this profile. The text is the start of its address.
 *   hasArchive the menu shows the page only to a user who can see an archive of deliveries or make one
 *   isAll    the page shows all data of a branch, and not one context
 *   context  tells if the bar above the page contains the authorities and the scenario time
 *   help     what the user can do here
 *   book     the chapter of the book with more information
 */
// [impl->dsn~ui-pages~1]
export const VIEWS = {
  start: { page: 'Start', title: 'Start', help: 'Find an object, or continue your work. The page also shows the reviews that wait for you, the problems in the data, and the quality gates at the scenario time.', book: 'why-cim' },
  objects: { page: 'Objects', title: 'Data', context: () => true, reload: 'Types and search', help: 'Select a type to see its objects, or select "Grid structure" to go from a region to its substations and lines. A star replaces each text in a search, for example T1*. Move the pointer to a name with a dotted line to see its description, or select it.', book: 'objects' },
  structure: { page: 'Structure', title: 'Grid structure', context: () => true, area: 'objects', reload: 'Grid structure', key: ['dataset', 'at'], help: 'Open a region, a substation or a voltage level to see what it contains. This view needs data with the classes of CGMES 3.0.', book: 'topology' },
  object: { page: 'Object', title: 'Object', context: () => true, area: 'objects', reload: 'One object', key: ['object'], help: 'The first table shows the values from the profile that creates the object. The other tables show more values from other profiles. A keyword such as EQ or SSH names the profile of each value. Names with a dotted line have a description.', book: 'profiles' },
  table: { page: 'Many', title: 'Table', context: () => true, area: 'objects', reload: 'Table of objects', key: ['type', 'at', 'mas', 'scenarioTime', 'start', 'version'], help: 'Select the columns that you need. The page remembers them for each type. To change values, select "Edit the table". You can paste cells from a spreadsheet. A CSV file can also add and delete objects.', book: 'work-with-cimnemom#work-with-a-spreadsheet' },
  edit: { page: 'Edit', title: 'Edit', context: ({ object, type }) => !object && !type, area: 'objects', key: ['object', 'type', 'at'], help: 'You change a copy of the data. A changed field shows its old value. If you delete an object in a study, its values at all other times disappear too. Other users see your changes only after you save them.', book: 'objects' },
  copy: { page: 'CopyObject', title: 'Copy an object', area: 'objects', key: ['object', 'at'], help: 'The copy gets new identifiers and contains the parts that you select. Its terminals have the same connections as the original.', book: 'objects' },
  move: { page: 'Move', title: 'Move objects', area: 'objects', key: ['dataset', 'from', 'to', 'objects', 'commit'], help: 'The page shows what a move to a different authority, a boundary or the common data does. Decide what happens to each link that the move cuts. The move is a part of your changes, and you can undo it.', book: 'work-with-cimnemom' },
  series: { page: 'Series', title: 'Time series', context: () => true, reload: 'Time series', key: ['dataset'], profile: SERIES_PROFILE, help: 'The page examines the mapping of time series. First correct the errors, because such a target gives no value. Then select a line of the table to see the objects without a series, with the largest value first. "Connect" opens the form of a new target for this object.', book: 'work-with-cimnemom#connect-the-grid-with-time-series' },
  diagrams: { page: 'Diagrams', title: 'Diagrams', context: () => true, reload: 'List of diagrams', help: 'Open a diagram or the map, or make a diagram from the data of a grid.', book: 'exchange' },
  diagram: { page: 'Drawing', title: 'Diagram', context: () => true, area: 'diagrams', reload: 'Diagram', key: ['object'], help: 'Select a part of the drawing to see its data. The list of colors also selects parts.', book: 'topology' },
  results: { page: 'Results', title: 'Results', context: () => true, reload: 'Results', key: ['dataset', 'at'], help: 'The page reads the results of a power flow (SV) for the selected authorities and compares them with the limits. It shows the highest loadings, the violated limits, the voltages and the losses, also for results from a file. If results are absent or not up to date, the page tells it. The loading of a line contains both ends, also the end at the border. A calculation possibly examines only one of them.', book: 'work-with-cimnemom#calculate-a-power-flow' },
  map: { page: 'Drawing', title: 'Map', context: () => true, area: 'diagrams', reload: 'Map', help: 'Select a part of the map to see its data. The list of colors also selects parts.', book: 'exchange' },
  draw: { page: 'Generate', title: 'New diagram', context: () => true, area: 'diagrams', help: 'The page makes a diagram from the connections in the data. You see the result before you save it.', book: 'topology' },
  projects: { page: 'Projects', title: 'Projects', key: ['dataset'], help: 'Each project has a target date and a branch of its own. The columns show if its changes agree with the parent and with the other open projects. Below the list, you can calculate the grid for a date in the future.', book: 'parallel-plans' },
  project: { page: 'Project', title: 'Project', area: 'projects', key: ['project'], help: 'Open the data of the project to change it. If the parent has newer data, select the correct side for each conflict. A model manager agrees to the project and later merges it.', book: 'parallel-plans' },
  calculation: { page: 'Calculation', title: 'Calculations', context: () => true, key: ['dataset'], rights: ['EDIT'], help: 'Calculate a power flow, examine outages (N-1), or find the free capacity for connections. You see the result of a power flow first in a copy. Then you can adopt it into the branch, or discard it. The two other calculations give a report and change no data. A power flow for many times also shows the worst time, and when each limit is violated. Select a time in the diagram with a click or with the arrow keys.', book: 'work-with-cimnemom#calculate-a-power-flow' },
  calculations: { page: 'Calculations', title: 'Your calculations', area: 'calculation', isFree: true, isGlobal: true, help: 'All your calculations in all datasets, with the newest one first. Select one to see its result. "Successful" means that there is a result, and not that the grid is safe. A stopped calculation keeps its values, but you cannot open or adopt it.', book: 'work-with-cimnemom#calculate-a-power-flow' },
  studies: { page: 'Studies', title: 'Studies', help: 'A study is a separate copy of the data for a period. Your changes in it have no effect on the official data.', book: 'work-with-cimnemom' },
  workflows: { page: 'Workflows', title: 'Workflows', key: ['dataset', 'group'], help: 'A workflow does some steps in sequence, for example a validation and a power flow. Select one to see its steps and to start it. You see only the workflows for the type of this dataset. "Supplied" marks a workflow of the installation. A model administrator can make and change workflows, or add one from a file.', book: 'work-with-cimnemom#let-a-workflow-do-the-routine' },
  workflow: { page: 'WorkflowEditor', title: 'Edit a workflow', area: 'workflows', key: ['dataset', 'group', 'from'], rights: ['CONFIGURE'], help: '"For" in the settings selects the type of the data. Checks and calculations are only for studies. Add a step with a button above the diagram, and then fill in its form. The sign "+" at an arrow selects the place for a new step. To connect two steps, draw a line from the lower point of a box to the next box, or select "After the step" in the form. After a check, select the answers for which the next step starts. The list and the JSON text show the same workflow. In the diagram and in the list, "Enter" goes to the form of a step, and "Escape" goes back. Nobody else sees your changes before you save them.', book: 'work-with-cimnemom#let-a-workflow-do-the-routine' },
  runs: { page: 'Runs', title: 'Runs of workflows', area: 'workflows', isFree: true, isGlobal: true, help: 'All runs in all datasets that you can see, with your open runs first. A run that failed tells its reason. Select it to correct the data and to continue.', book: 'work-with-cimnemom#let-a-workflow-do-the-routine' },
  run: { page: 'Run', title: 'Run of a workflow', area: 'workflows', isFree: true, isGlobal: true, key: ['run'], help: 'The table shows each step with its status and its result. For a step that was not necessary, it shows the reason. "Successful, with remarks" means that the run is complete, but you must read its remarks. After a failure, correct the data and select "Continue". Complete steps stay complete.', book: 'work-with-cimnemom#let-a-workflow-do-the-routine' },
  compare: { page: 'Compare', title: 'Compare studies', area: 'differences', help: 'The page shows what is different between a study and its start, or between two studies.', book: 'work-with-cimnemom' },
  differences: { page: 'Differences', title: 'Compare', context: () => true, key: ['dataset'], help: 'Select a second state: a different time, version or authority, or the result of a calculation. The table shows what is different. Select a line to see its objects, with the largest difference first.', book: 'work-with-cimnemom' },
  overview: { page: 'Overview', title: 'Models', reload: 'Models', isAll: true, help: 'A row is one authority and one profile. A column is one scenario time. Each cell shows the last exchanged version. At the end, you can copy the data of one time to a different one.', book: 'model-header' },
  validation: { page: 'Validation', title: 'Validation', context: ({ report }) => !report, key: ['dataset'], help: 'The first table shows which quality gates the data passes. Below it, you can select a rule set and start a validation. The report shows each object with a problem. A user with the right "Rules" can change the severity of a rule there.', book: 'work-with-cimnemom#quality-gates' },
  review: { page: 'Review', title: 'Review', key: ['dataset', 'at'], help: 'A change set asks a model manager to approve the changes of a branch. A decision needs only this page.', book: 'work-with-cimnemom' },
  changes: { page: 'Changes', title: 'Your changes', key: ['dataset', 'at'], help: 'These changes are only in your copy. Save them to give them to other users, or discard them.', book: 'work-with-cimnemom' },
  context: { page: 'Context', title: 'Context', context: () => true, reload: 'Context', help: 'The page tells which models belong together, which ones the service left out, and why.', book: 'model-header' },
  history: { page: 'History', title: 'History', reload: 'History', isFree: true, isAll: true, key: ['graph'], help: 'All commits, imports and exports, starting with the newest one. You can undo a commit after a preview.', book: 'model-header' },
  commit: { page: 'Commit', title: 'Commit', area: 'history', isFree: true, key: ['commit'], help: 'One version of the data, with the objects that it changed. An undo makes a new commit with the opposite changes.', book: 'model-header' },
  files: { page: 'Files', title: 'Import and export', isFree: true, isGlobal: true, help: 'Import the files of a grid, or export the models of a context. Keep your files until the page tells that they are saved. The page also has the names of the objects in other systems, and the last exchanges.', book: 'work-with-cimnemom' },
  deliveries: { page: 'Deliveries', title: 'Deliveries', isFree: true, isGlobal: true, hasArchive: true, key: ['archive'], help: 'An archive keeps the grid models that other authorities send. It is separate from the datasets. The table shows which authority delivered data for which hour. A delivery is all files of one authority for one hour in one import. Imports overlap, and the newest complete delivery applies. Select an hour to see its files. With the keyboard, use the arrow keys and Enter.', book: 'model-header' },
  delivery: { page: 'Delivery', title: 'One hour', area: 'deliveries', isFree: true, isGlobal: true, key: ['archive', 'authority', 'time', 'step'], help: 'The page shows all deliveries of an authority for one hour, with the newest one first. It tells which one applies, and why. Select the name of a file to get the original file.', book: 'model-header' },
  imports: { page: 'Imports', title: 'Imports', area: 'deliveries', isFree: true, isGlobal: true, key: ['archive'], help: 'Select ZIP archives and CIMXML files to send them to the archive. All files of one selection are one import. The deliveries appear in the week after the end of the import. The table also shows the imports of programs.', book: 'model-header' },
  import: { page: 'Import', title: 'Import', area: 'deliveries', isFree: true, isGlobal: true, key: ['archive', 'import'], help: 'The page shows what one import brought, and each file with a problem. A model manager can delete the import.', book: 'model-header' },
  archives: { page: 'Archives', title: 'Archives', area: 'deliveries', isFree: true, isGlobal: true, rights: ['CONFIGURE'], help: 'An archive tells which profiles a complete delivery needs. Each archive can have its own permissions.' },
  datasets: { page: 'Datasets', title: 'Datasets', isFree: true, isGlobal: true, rights: ['EDIT', 'CONFIGURE'], help: 'Load, unload and delete branches, add schemas, set the type of the data, or make a dataset.', book: 'work-with-cimnemom' },
  rules: { page: 'Rules', title: 'Rules', rights: ['EDIT', 'CONFIGURE', 'RULES'], key: ['dataset'], help: 'A rule set contains shapes (SHACL) for one task. Select its name to see its settings and its rules. There, a user with the right "Rules" can give a rule a different severity, or make the rule set a quality gate.', book: 'work-with-cimnemom#quality-gates' },
  permissions: { page: 'Permissions', title: 'Permissions', isFree: true, isGlobal: true, help: 'A permission lets a role, a group or a user do operations on the data of an authority and a profile.' },
  settings: { page: 'Settings', title: 'Settings', isFree: true, isGlobal: true, help: 'Your settings apply to all pages.' },
}
export const FIRST = 'start'
/** Pages with a new name. A saved link with the old name opens them. */
// [impl->dsn~study-names~1]
export const OLD_VIEWS = new Map([['scenarios', 'studies']])
// [impl->dsn~ui-context-bar~3]
// [impl->dsn~ui-scenario-time~2]
/** These pages have no context in the bar, but they show or change the data of one scenario time. */
const WITH_TIME = ['start', 'overview', 'copy', 'move', 'review', 'changes', 'commit', 'files']
/** The address of such a page must contain the scenario time. */
export const hasTime = (selection) => hasContext(selection) || WITH_TIME.includes(selection.view)
export const hasContext = (selection) => Boolean(VIEWS[selection.view].context?.(selection))
export const bookOf = (view) => VIEWS[view].book ? `${BOOK}${VIEWS[view].book}` : ''

/** The pages with one entry in the menu. A line with links above the content connects them. */
export const PARTS = { objects: [['objects', 'All types'], ['structure', 'Grid structure']], differences: [['differences', 'Versions and times'], ['compare', 'Studies']], calculation: [['calculation', 'New calculation'], ['calculations', 'Your calculations']], workflows: [['workflows', 'Workflows of the dataset'], ['runs', 'All runs']], deliveries: [['deliveries', 'Week'], ['imports', 'Imports'], ['archives', 'Archives']] }

/** The menu. The groups are the types of work, because one user usually does only some of them. */
export const MENU = [['Work', ['start', 'objects', 'series', 'diagrams', 'results', 'projects', 'calculation', 'studies', 'workflows', 'files', 'deliveries']], ['Check', ['validation', 'review', 'differences', 'history', 'overview', 'context']], ['Manage', ['datasets', 'rules', 'permissions', 'settings']]]
// [impl->dsn~ui-menu~6]
/** The groups that only show their title until the user opens them. Most users seldom need their pages. */
export const CLOSED_GROUPS = ['Manage']
/**
 * The menu for the rights of a user and for the profiles of a dataset. The page that is open is always a part of it.
 * @param profiles the addresses of the profiles
 * @param archives the archives of deliveries that the user can see
 */
export const menuFor = (rights, view, profiles = [], archives = []) => MENU.map(([group, views]) => [group, views.filter((name) => {
  const { rights: needed, profile, hasArchive } = VIEWS[name]
  return areaOf(view) === name || (!needed || needed.some((right) => rights.includes(right))) && hasProfile(profiles, profile) && (!hasArchive || archives.length > 0 || rights.includes('CONFIGURE'))
})])
/** The links above the content. The page that is open is always one of them. */
export const partsFor = (view, rights) => PARTS[areaOf(view)].filter(([name]) => name === view || !VIEWS[name].rights || VIEWS[name].area === undefined || VIEWS[name].rights.some((right) => rights.includes(right)))
export const hasProfile = (profiles, start) => !start || profiles.some((address) => address.startsWith(start))
/** A page that the header shows. */
export const HEADER = ['changes']
export const areaOf = (view) => VIEWS[view].area ?? view

/** The pages with a reload, and their names for the user. */
export const RELOADS = Object.fromEntries(Object.entries(VIEWS).filter(([, view]) => view.reload).map(([name, view]) => [name, view.reload]))

/** A page keeps its state while this text stays the same. The content of one object is never visible below the address of a different one. */
export const keyOf = (selection) => JSON.stringify([selection.view, ...(VIEWS[selection.view].key ?? []).map((name) => selection[name])])
