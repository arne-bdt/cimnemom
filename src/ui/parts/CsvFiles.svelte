<script>
  import { tick } from 'svelte'
  import { Button, Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { internalOf, may } from '../lib/access.js'
  import { MAX_STATEMENTS, describeChanges, possibleGaps } from '../lib/changes.js'
  import * as csv from '../lib/csv.js'
  import { NO_OTHERS, deletionProblem, deletionRule, keptResults, lockedText, messageEnd, othersText, readOthers, withoutResults } from '../lib/deletion.js'
  import { changeable, defaultTarget, targetsFor } from '../lib/edit.js'
  import { save } from '../lib/files.js'
  import { NO_FILTER } from '../lib/model.js'
  import { counted, namesOfProperties, readable } from '../lib/names.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { newIdentifier } from '../lib/session.js'
  import { MAX_ROWS, columnsOf } from '../lib/table.js'
  import { NO_UNITS, useTerms } from '../lib/terms.svelte.js'
  import { NO_GAPS, readBrokenLinks, readNamed, readNames } from '../lib/view.js'
  import { localName } from '@cimnemom/cim'
  import BrokenLinks from './BrokenLinks.svelte'
  import ChangeTable from './ChangeTable.svelte'
  /**
   * The export and the import of the objects of one type. The tag of the design item is in the file csv.js.
   * @param result    what the page read
   * @param columns   selects the columns of the user, or null for the usual ones
   * @param isBlocked the user has inputs in the table that the import would delete, or the page loads new data
   * @param send      sends the changes as one commit, together with a rule for the other times of a study
   */
  let { selection, data, result, task, run, send, canEdit, columns, isBlocked, isPreview = $bindable(false), onready } = $props()
  const terms = useTerms()
  const isBusy = $derived(Boolean(task.text) || isBlocked)
  const typeName = $derived(localName(selection.type))
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  let hasUnits = $state(false)
  let hasComma = $state(csv.readComma())
  let notes = $state.raw([])
  let heading = $state(null)
  /** The file that the user examines */
  let opened = $state.raw(null)
  let preview = $state.raw(null)
  $effect(() => { isPreview = Boolean(opened) })
  const close = () => { opened = preview = null }
  const dataOf = ({ context: { report } }) => [selection.type, report.commit, ...report.models.map((item) => item.data)].join(' ')
  // The preview is correct only for the data that it used.
  $effect(() => { if (opened && opened.data !== dataOf(result)) { close(); notes = ['The data changed in the meantime. Import the file again.'] } })

  const progress = (text) => (ready, all) => { task.text = `${text}: ${ready.toLocaleString('en')} of ${counted(all, 'object')}` }
  const options = async (list) => {
    if (hasUnits && !await terms.load(list.map((column) => column.property))) throw new Error(NO_UNITS)
    return { hasComma, unitOf: hasUnits ? ({ property }) => terms.get(property)?.unit?.text ?? '' : null }
  }
  /** The user selects one type for this file, and sees its columns. Thus the file can contain internal data, but the page tells it. */
  // [impl->dsn~ui-csv~6]
  const internal = $derived(internalOf(result.rows.flatMap((row) => row.sections.filter((section) => section.fields.some((field) => field.before.length)).map((section) => section.profile))))
  const exportFile = () => run('Export', async () => {
    const source = result
    const report = progress('Export')
    const rows = await source.readRows(source.objects, (ready) => report(ready, source.objects.length))
    const all = columnsOf(rows)
    const list = columns ? columns(all) : csv.usedColumns(rows, all)
    const links = list.filter(({ kind }) => kind === 'link').map(({ property }) => property)
    const targets = [...new Set(rows.flatMap((row) => links.flatMap((property) => row.cells.get(property)?.field.before.map(({ value }) => value) ?? [])))]
    task.text = 'Export: names of the links'
    const names = await readNames(source.context, targets)
    save(`${typeName}.csv`, csv.writeCsv(rows, list, { ...await options(list), nameOf: (iri) => names.get(iri)?.name ?? '', hasTypes: rows.some((row) => row.type !== selection.type) }), 'text/csv')
    onready(source.absent ? `The file does not contain all objects. ${source.absent}` : `The file contains ${counted(rows.length, 'object')}.`)
  })
  const exportEmpty = () => run('Make the empty file', async () => {
    const source = result
    const list = csv.emptyColumns(columnsOf([...(await source.readPatterns()).values()].flat()))
    save(`${typeName}-empty.csv`, csv.writeCsv([], list, { ...await options(list), hasTypes: source.kinds.length > 1 }), 'text/csv')
    onready(`The empty file has ${counted(list.length, 'column')}. You can delete the columns that you do not need.`)
  })

  const place = $derived(`${selection.dataset} ${selection.into}`)
  function open(event) {
    const [file] = event.target.files
    event.target.value = ''
    if (file) run('Read the file', async () => {
      close()
      notes = []
      onready('')
      // The page can load the same data again during these steps.
      const source = result
      const text = csv.decode(await file.arrayBuffer())
      const content = csv.readFile(text, MAX_ROWS)
      const objects = content.lines.map(({ object }) => object).filter(Boolean)
      const report = progress('Read the objects')
      const [patterns, rows] = [await source.readPatterns(), await source.readRows(objects, (ready) => report(ready, objects.length))]
      const all = columnsOf([...[...patterns.values()].flat(), ...rows])
      const models = changeable(source.context.report.models)
      // Until the user selects the data, the row with the most properties applies. Each data has possibly different profiles.
      const first = new Map([...patterns].map(([type, list]) => [type, list.find(({ home }) => home === defaultTarget(targetsFor(models, source.context.classes, type))) ?? list.toSorted((a, b) => b.cells.size - a.cells.size)[0]]))
      const { entries, problems } = csv.readEntries(content, { rows, patterns: first, type: selection.type, columns: all, newIdentifier })
      const { context } = source
      const names = csv.namesIn(entries)
      task.text = 'Examine the values'
      await tick()
      const settings = { classes: context.classes, named: names.length ? await readNamed(context, names) : new Map(), choices: await source.readChoices(all), fields: source.fields, hasComma, results: keptResults(data.session, context.report.models) }
      const plan = csv.planOf(entries, settings)
      notes = csv.describe([...problems, ...plan.problems])
      if (notes.length) return
      const added = entries.filter(({ row }) => row.isNew)
      const types = new Set(added.map(({ row }) => row.type))
      const wanted = new Set(added.map(({ cells }) => cells.find(({ name }) => name === 'IdentifiedObject.name')?.text.trim()))
      const alike = [...settings.named].filter(([name]) => wanted.has(name)).flatMap(([, list]) => list.filter(({ type }) => types.has(type)).map(({ iri }) => iri)).slice(0, MAX_ROWS)
      const warning = csv.warningFor({ alike: alike.length ? csv.alikeIn(entries, await source.readRows(alike), settings) : 0, isKnown: added.length > 0 && csv.isKnownFile(place, text) })
      filter = NO_FILTER
      opened = { name: file.name, data: dataOf(source), source, text, entries, settings, warning, questions: questionsFor(source, types) }
      await show(new Map(opened.questions.map(({ key, proposal }) => [key, proposal]))).catch((error) => { close(); throw error })
      await tick()
      heading?.focus()
    })
  }

  /** One question for all types that the same data can create. Without a choice, there is no question. */
  function questionsFor(source, types) {
    const { report, classes } = source.context
    const models = changeable(report.models)
    const groups = Map.groupBy(types, (type) => targetsFor(models, classes, type).map(({ data }) => data).join(' '))
    return [...groups].map(([key, list]) => {
      const targets = targetsFor(models, classes, list[0])
      return { key, types: list, proposal: defaultTarget(targets), targets: targets.map((item) => ({ graph: item.data, text: dataText(placeOf(item.data, data.entries)) })) }
    }).filter(({ targets }) => targets.length > 1)
  }
  /** Calculate the preview, again after each answer. */
  async function show(homes) {
    const { source, entries, settings, questions } = opened
    if ([...homes.values()].includes('')) { preview = { homes, isOpen: true }; return }
    const homeOf = ({ type, home }) => homes.get(questions.find(({ types }) => types.includes(type))?.key) ?? home
    const now = entries.map((entry) => entry.row.isNew ? { ...entry, row: { ...source.patternOf(entry.row.type, homeOf(entry.row)), object: entry.row.object } } : entry)
    const { changes, counts, missing, problems } = csv.planOf(now, settings)
    if (problems.length) { preview = { homes, notes: csv.describe(problems) }; return }
    const { context } = source
    const deleted = now.filter(({ isDeleted }) => isDeleted).map(({ row }) => row.object)
    const others = deleted.length ? await readOthers(data, context.report, selection.mas, deleted) : NO_OTHERS
    const described = changes.length <= MAX_STATEMENTS ? csv.withNewObjects(await describeChanges(data, changes, { before: context.report.commit, first: 'before' }), now) : null
    const { targets, hasMore } = described ? possibleGaps(described.objects, changes) : { targets: [], hasMore: false }
    const gaps = targets.length ? await readBrokenLinks(deleted.length ? withoutResults(context, settings.results) : context, targets, changes) : NO_GAPS
    await terms.load([...new Set([...missing.keys(), ...described ? changes.map(({ property }) => property) : []])])
    preview = { homes, changes, counts, missing, described, gaps, hasMore, deleted, others }
  }
  const answer = (key, graph) => { if (preview.homes.get(key) !== graph) run('Calculate the preview', () => show(new Map([...preview.homes, [key, graph]]))) }

  const apply = () => run('Add to your changes', async () => {
    const { changes, counts, deleted, others } = preview
    const text = textFor(counts)
    await send(result, changes, `Import a table of the type ${typeName}: ${text}${messageEnd(others)}`, deletionRule(deleted, others.graphs)).catch((error) => {
      throw error.code === 'too_large' ? new Error('The file contains too many changes for the service. Divide it into smaller files. Nothing changed.') : deleted.length ? deletionProblem(error, data.entries) : error
    })
    if (counts.added) csv.rememberFile(place, opened.text)
    close()
    onready(`Your copy now contains these changes: ${text}. Other users see them after you save your changes.${counts.added ? ' To change the new objects with a file, export the table again. Then the file has their identifiers.' : ''}`)
  })
  const textFor = ({ added, changed, deleted }) => [[added, 'new'], [changed, 'changed'], [deleted, 'deleted']].filter(([count]) => count).map(([count, word]) => `${counted(count, `${word} object`)}`).join(', ')
  /** The filter of the preview is not a part of the address, because the address cannot contain the file. */
  let filter = $state.raw(NO_FILTER)
</script>

{#if !opened}
  <!-- Without objects, a file is the usual way to add them. Thus the part is open then. -->
  <details class="selection" open={!result.objects.length}><summary>CSV</summary><div class="csv">
    {#if internal.length}<p role="status">This table contains internal data ({internal.join(', ')}). The CSV file can also contain it.</p>{/if}
    <div class="buttons">
    <Button size="small" kind="tertiary" disabled={isBusy || !result.objects.length} on:click={exportFile}>Export<span class="hidden">{' '}as CSV</span></Button>
    <Button size="small" kind="tertiary" disabled={isBusy || !result.kinds.length} on:click={exportEmpty}>Empty file</Button>
    {#if canEdit}<label class="bx--btn bx--btn--tertiary bx--btn--sm picker" for="csv" aria-disabled={isBusy}>Import<span class="hidden">{' '}a CSV file</span></label>
      <input class="hidden" id="csv" type="file" accept=".csv,.txt" disabled={isBusy} onchange={open} />{/if}
    </div><div class="options">
    <Checkbox labelText="Decimal comma" checked={hasComma} on:check={(event) => { hasComma = event.detail; csv.writeComma(hasComma) }} />
    <Checkbox labelText="Line with the units" bind:checked={hasUnits} />
    </div>
    {#if !canEdit && may('EDIT')}<p class="reason">Edit first to import</p>{/if}
  </div></details>
  {#if notes.length}<section class="problem" role="alert"><h2>The file was not imported</h2><ul>{#each notes as note}<li>{note}</li>{/each}</ul></section>{/if}
{:else if preview}
  <h2 tabindex="-1" bind:this={heading}>Preview of {opened.name}</h2>
  {#each opened.questions as { key, types, targets } (key)}
    <div class="question"><Select size="sm" labelText={opened.questions.length > 1 ? `Data for the new objects of the type ${types.map(titleOf).join(', ')}` : 'Data for the new objects'} selected={preview.homes.get(key)} disabled={Boolean(task.text)} on:update={(event) => answer(key, event.detail)}>
      {#if !preview.homes.get(key)}<SelectItem value="" text="Select the data" />{/if}
      {#each targets as { graph, text } (graph)}<SelectItem value={graph} {text} />{/each}
    </Select></div>
  {/each}
  {#if preview.notes}<section class="problem" role="alert"><h3>The file does not agree with this data</h3><ul>{#each preview.notes as note}<li>{note}</li>{/each}</ul></section>
  {:else if preview.isOpen}<p role="status">More than one model can contain the new objects. Select one to see the preview.</p>
  {:else}
    {const { counts, missing } = $derived(preview)}
    <ul class="counts" aria-label="Numbers of the preview">{#each [['new', counts.added], ['changed', counts.changed], ['deleted', counts.deleted], ['equal', counts.equal]] as [word, count] (word)}<li class={[word, !count && 'none']}><strong>{count.toLocaleString('en')}</strong> {word}</li>{/each}</ul>
    {#if counts.values}<p class="problem">Empty cells delete {counted(counts.values, 'value')}.</p>{/if}
    {#if preview.others.isStudy}<p class="problem">The file deletes {counted(counts.deleted, 'object')} in the selected context. {lockedText(preview.others, counts.deleted) || othersText(preview.others, counts.deleted)}</p>{/if}
    {#if missing.size}{const labels = $derived(namesOfProperties([...missing.keys()], terms.mode))}<p class="problem">The schema makes these values of the new objects necessary: {[...missing].map(([property, count]) => `${labels.get(property)} (absent in ${count.toLocaleString('en')})`).join(', ')}. You can add them later.</p>{/if}
    {#if opened.warning}<p class="problem" role="alert">{opened.warning}</p>{/if}
    <BrokenLinks {selection} {...preview.gaps} hasMore={preview.hasMore} />
  {/if}
  <div class="row">
    {#if preview.changes?.length}<Button size="small" disabled={Boolean(task.text) || preview.others.locked.length > 0} on:click={apply}>Add to your changes</Button>{/if}
    <Button size="small" kind="ghost" disabled={Boolean(task.text)} on:click={close}>{preview.changes?.length !== 0 ? 'Cancel' : 'Close'}</Button>
    {#if preview.changes?.length === 0}<p class="reason" role="status">The file changes nothing.</p>{/if}
  </div>
  {#if preview.described?.objects.length}<ChangeTable selection={{ ...selection, ...filter }} result={preview.described} navigate={(change) => { filter = { ...filter, ...change } }} />
  {:else if preview.changes?.length}<p>There are too many changes for a table. The page also did not examine the links.</p>{/if}
{/if}
