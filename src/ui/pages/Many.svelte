<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Search } from 'carbon-components-svelte'
  import { query } from '../lib/api.js'
  import { sendChanges } from '../lib/changes.js'
  import * as edit from '../lib/edit.js'
  import { save } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { keyProperties } from '../lib/keys.js'
  import { counted, choiceName, namesOfProperties, readable } from '../lib/names.js'
  import { findProposals, readContext } from '../lib/find.js'
  import { ROWS, allObjectsQuery, identifier, membersOf, readSearch, searchQuery } from '../lib/objects.js'
  import { COLUMNS, settingOf } from '../lib/settings.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { columnScale, isNumeric, largeChange } from '../lib/units.js'
  import { localName, profileOf, withSubclasses } from '@cimnemom/cim'
  import { isEdit, readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { inParallel } from '../lib/tasks.js'
  import * as table from '../lib/table.js'
  import { readNames } from '../lib/view.js'
  import Columns from '../parts/Columns.svelte'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import LinkCell from '../parts/LinkCell.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Problem from '../parts/Problem.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, reload, settings } = $props()
  const terms = useTerms()
  const title = $derived(terms.mode === 'cim' ? localName(selection.type) : readable(selection.type))
  let hasUnits = $state(false)
  let hasAllDigits = $state(false)
  const MAX_COLUMNS = 8

  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  const canEdit = $derived(isEdit(selection))
  let texts = $state.raw(new Map())
  let search = $state('')
  // A reload gives a new selection with the same content. The text of the user must stay.
  const searched = $derived(selection.search)
  $effect(() => { search = searched })
  const task = new Task(() => reload(), 'The data changed after you opened this table, for example in a different window. The page shows the newest data now.')
  const run = (text, action) => { ready = ''; return task.run(text, action) }
  let notes = $state.raw([])
  let ready = $state('')
  let pending = $state.raw(null)
  const link = (change) => model.writeSelection({ ...selection, ...change })

  const load = $derived.by(() => {
    const [now, wanted, pageNow] = [data, selection, page]
    return async (signal) => {
      const shared = await readContext(now, wanted)
      const ask = (sparql) => query(now.base, shared.key, sparql, signal)
      const context = { ...shared, ask }
      const { report: { models }, classes, graphs } = context
      const { types } = membersOf(context.types.find((item) => item.type === wanted.type) ?? { type: wanted.type, graphs: [], parts: [] })
      const targets = [...new Set(types.flatMap((type) => edit.targetsFor(models, classes, type)))]
      const homes = targets.map((item) => item.data)
      if (!homes.length) return { context, isEmpty: true }
      const version = new URLSearchParams(model.versionParameters(wanted.at))
      const all = wanted.search ? readSearch(await ask(searchQuery(wanted.search, graphs, classes, types)), classes).objects.map((object) => object.iri)
        : (await ask(allObjectsQuery(types, [...new Set(targets.map((item) => item.graph))], classes, table.MAX_ROWS + 1))).filter((row) => row.object).map((row) => row.object.value)
      const objects = all.slice(0, table.MAX_ROWS)
      const fields = edit.readFields(await query(now.base, version, edit.fieldsQuery([...new Set(types.flatMap((type) => edit.classesOf(classes, type)))]), signal))
      const settings = { types, homes, models, fields, classes }
      const stored = [...new Set(models.map((item) => item.data))]
      /** Small queries, because one query for thousands of objects can be slower than the time limit. */
      const readRows = async (list) => {
        const blocks = []
        for (let start = 0; start < list.length; start += table.BLOCK) blocks.push(list.slice(start, start + table.BLOCK))
        const answers = await inParallel(blocks.map((block) => () => query(now.base, version, table.manyFactsQuery(block, stored), signal)))
        const failed = answers.find((answer) => answer.error)
        if (failed) throw failed.error
        return blocks.flatMap((block, i) => table.readRows(answers[i].value, { objects: block, ...settings }))
      }
      const rows = await readRows(objects.slice(pageNow * ROWS, (pageNow + 1) * ROWS))
      const columns = table.columnsOf(rows)
      const readChoices = async (list) => {
        const enumerations = [...new Set(list.filter((column) => column.kind === 'choice').map((column) => column.range))]
        const found = enumerations.length ? await query(now.base, version, edit.choicesQuery(enumerations), signal) : []
        return new Map(enumerations.map((name) => [name, found.filter((row) => row.enumeration.value === name).map((row) => row.choice.value).sort()]))
      }
      const links = [...new Set(rows.flatMap((row) => [...row.cells.values()].filter(({ field }) => field.kind === 'link').flatMap(({ field }) => field.before.map((value) => value.value))))]
      const [choices, names] = await Promise.all([readChoices(columns), readNames(context, [...links, ...rows.map((row) => row.object)])])
      await terms.load(columns.map((column) => column.property))
      return { context, hasTypes: types.length > 1, objects, isComplete: all.length <= table.MAX_ROWS, rows, columns, choices, names, readRows, readChoices }
    }
  })

  const chosen = $derived(settingOf(settings.list, COLUMNS).value[selection.type])
  function visible(columns) {
    if (chosen) return columns.filter((column) => chosen.includes(column.property))
    // The object has a column of its own, thus its name is not one of the usual columns.
    const used = columns.filter((column) => column.count && column.kind !== 'fixed' && column.name !== 'IdentifiedObject.name')
    const first = keyProperties(used.map((column) => column.property), MAX_COLUMNS)
    return used.filter((column) => first.includes(column.property))
  }
  /** The user enters the values with the unit of the schema. */
  function scaleFor(rows, column) {
    const scale = columnScale(canEdit ? [] : rows.flatMap((row) => row.cells.get(column.property)?.field.before.map(({ value }) => value) ?? []), terms.get(column.property)?.unit)
    return hasAllDigits ? { ...scale, decimals: null } : scale
  }
  const nameOf = (result, row) => ({ ...result.names.get(row.object), iri: row.object, name: row.sections[0].fields.find((field) => field.name === 'IdentifiedObject.name')?.before[0]?.value })
  const cellKey = (row, column) => `${row.object} ${column.property}`
  const textAt = (row, column) => texts.get(cellKey(row, column)) ?? table.textOf(row.cells.get(column.property).field)
  const enter = (key, value) => { texts = new Map([...texts, [key, value]]); ready = '' }
  /** The objects to which a property can refer */
  const findFor = (result, field) => async (text, signal) => {
    const allowed = new Set(withSubclasses(result.context.classes, field.range))
    if (identifier(text)) return (await findProposals(data, { ...selection, type: '' }, text, signal)).filter(({ object }) => allowed.has(object?.type))
    const types = result.context.types.filter((item) => item.count && allowed.has(item.type)).map((item) => item.type)
    if (!types.length) return []
    return readSearch(await query(data.base, result.context.key, searchQuery(text, result.context.graphs, result.context.classes, types, 50), signal), result.context.classes).objects.slice(0, 8).map((object) => ({ object }))
  }
  /** The names of the objects that the user selected in a cell */
  let selected = $state.raw(new Map())
  function goToProblem() {
    const cell = document.querySelector('.cell[aria-invalid="true"]')
    cell?.scrollIntoView({ block: 'center', inline: 'center' })
    cell?.focus({ preventScroll: true })
  }
  function paste(event, result, columns, row, column) {
    const text = event.clipboardData?.getData('text/plain') ?? ''
    // The browser pastes one value itself.
    if (!/[\t\n]/.test(text.replace(/\r?\n$/, ''))) return
    event.preventDefault()
    texts = new Map([...texts, ...table.pasteCells(text, result.rows, columns, row, column)])
    ready = ''
  }

  const apply = (result, changes) => run('Add to your changes', async () => {
    const count = new Set(changes.map((change) => change.subject)).size
    await sendChanges(data.base, selection.at.slice('branch='.length), changes, { author: readAuthor(), message: `Change ${counted(count, 'object')} of the type ${localName(selection.type)}`, expected: result.context.report.commit })
    texts = new Map()
    pending = null
    ready = `${counted(count, 'object has', 'objects have')} new values in your copy. Other users see them after you save your changes.`
    reload()
  })
  const exportCsv = (result) => run('Export', async () => {
    const rows = await result.readRows(result.objects)
    const columns = chosen ? visible(table.columnsOf(rows)) : table.columnsOf(rows).filter((column) => column.count)
    if (hasUnits) await terms.load(columns.map((column) => column.property))
    save(`${localName(selection.type)}.csv`, table.writeTable(rows, columns, hasUnits ? ({ property }) => terms.get(property)?.unit?.text ?? '' : null), 'text/csv')
    ready = result.isComplete ? `The file contains ${counted(rows.length, 'object')}.` : `The file contains only the first ${rows.length.toLocaleString('en')} objects. Search for a name to select fewer objects.`
  })
  function importCsv(event, result) {
    const [file] = event.target.files
    event.target.value = ''
    if (file) run('Read the file', async () => {
      pending = null
      notes = []
      const text = table.decode(await file.arrayBuffer())
      // An object that is not on this page can have more columns.
      const rows = await result.readRows(table.readCsv(text, []).objects.slice(0, table.MAX_ROWS))
      const columns = table.columnsOf([...result.rows, ...rows])
      const { problems, objects, texts: values } = table.readCsv(text, columns)
      notes = problems
      if (problems.length) return
      const known = new Set(rows.map((row) => row.object))
      const found = table.tableChanges(rows, values, await result.readChoices(columns))
      notes = [...objects.filter((object) => !known.has(object)).map((object) => `This context has no ${localName(selection.type)} with the identifier ${object}.`),
        ...[...found.problems].map(([cell, text]) => `${localName(cell.slice(cell.indexOf(' ') + 1))} of ${cell.slice(0, cell.indexOf(' '))}: ${text}`)].slice(0, 20)
      if (!notes.length) pending = { name: file.name, changes: found.changes, count: new Set(found.changes.map((change) => change.subject)).size }
    })
  }
</script>

<svelte:head><title>{title} as a table – {selection.dataset} – cimnemom</title></svelte:head>
<svelte:window onbeforeunload={(event) => { if (texts.size) event.preventDefault() }} />

{#snippet columnHeader({ property, title, scale, source })}<Term iri={property} name={title} unit={scale.text} profile={source} />{/snippet}

<nav class="path" aria-label="Path"><ol><li><a href={link({ view: 'objects', type: '', search: '', page: '' })}>All types</a></li><li><a href={link({ view: 'objects', search: '', page: '' })}>{title}</a></li></ol></nav>
<h1>{title} as a table</h1>
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<div aria-live="polite">
  {#if task.text}<InlineLoading description={`${task.text} …`} />{/if}
  {#if ready}<InlineNotification kind="success" lowContrast hideCloseButton focusOnOpen={false} title="Ready" subtitle={ready} />{/if}
</div>
{#if task.problem}<Problem error={task.problem} />{/if}

<Loader {load} title="The table did not load">
  {#snippet children(result)}
    <Gaps report={result.context.report} {selection} />
    {#if result.isEmpty}
      <p>No profile in this context creates objects of this type.</p>
    {:else}
      {const columns = $derived(visible(result.columns))}
      {const labels = $derived(namesOfProperties(result.columns.map((column) => column.property), terms.mode))}
      {const nameColumn = $derived(result.columns.find((column) => column.name === 'IdentifiedObject.name' && column.kind === 'value' && !columns.includes(column)))}
      {const entered = $derived(table.tableChanges(result.rows, texts, result.choices))}
      <form class="search" onsubmit={(event) => { event.preventDefault(); navigate({ search: search.trim(), page: '' }) }}>
        <Search bind:value={search} disabled={texts.size > 0} labelText="Search for a name" placeholder="Name, for example T1*" />
        <Button type="submit" size="field" disabled={texts.size > 0}>Search</Button>
      </form>
      <Columns type={selection.type} all={result.columns.map((column) => column.property)} shown={columns.map((column) => column.property)} names={labels} {settings} />
      <div class="row">
        {#if canEdit}
          <Button size="small" disabled={Boolean(task.text) || !entered.changes.length || entered.problems.size > 0} on:click={() => apply(result, entered.changes)}>Add to your changes</Button>
          <Button size="small" kind="ghost" disabled={Boolean(task.text) || !texts.size} on:click={() => { texts = new Map() }}>Cancel</Button>
          {#if entered.problems.size}<p class="reason missing" role="alert">{counted(entered.problems.size, 'cell has', 'cells have')} an incorrect value. <button type="button" class="plain" onclick={goToProblem}>Go to the first one</button></p>
          {:else if !entered.changes.length}<p class="reason" role="status">You changed no value.</p>{/if}
        {:else if result.objects.length}<StartEdit {selection} {navigate} change={{}}>Edit the table</StartEdit>{/if}
        <Button size="small" kind="tertiary" disabled={Boolean(task.text) || !result.objects.length} on:click={() => exportCsv(result)}>Export as CSV</Button>
        {#if columns.length}<Checkbox labelText="Add a line with the units" bind:checked={hasUnits} />{/if}
        {#if !canEdit && columns.some((column) => isNumeric(column.datatype))}<Checkbox labelText="Show all digits" bind:checked={hasAllDigits} />{/if}
        {#if canEdit}<label class="bx--btn bx--btn--tertiary bx--btn--sm picker" for="csv" aria-disabled={Boolean(task.text)}>Import a CSV file</label>
          <input class="hidden" id="csv" type="file" accept=".csv,.txt" disabled={Boolean(task.text) || texts.size > 0} onchange={(event) => importCsv(event, result)} />{/if}
      </div>
      {#if notes.length}<section class="problem" role="alert"><h2>The file was not imported</h2><ul>{#each notes as note}<li>{note}</li>{/each}</ul></section>{/if}
      {#if pending}
        <section class="problem"><h2>{pending.name}</h2>
          {#if pending.count}<p>This file changes {counted(pending.count, 'object')}. An empty cell deletes a value.</p><Button size="small" disabled={Boolean(task.text)} on:click={() => apply(result, pending.changes)}>Add the file to your changes</Button>{:else}<p>This file contains no new values.</p>{/if}
          <Button size="small" kind="ghost" on:click={() => { pending = null }}>Close</Button></section>
      {/if}
      <p role="status">{result.isComplete ? '' : 'More than '}{counted(result.objects.length, 'object')}. This is page {page + 1} of {Math.max(1, Math.ceil(result.objects.length / ROWS))}.</p>
      <Table label="Objects as a table" columns={['Object', ...result.hasTypes ? ['Type'] : [], ...columns.map((column) => ({ header: columnHeader, property: column.property, source: [...new Set(result.rows.map((row) => row.cells.get(column.property)?.key).filter(Boolean).map(profileOf))], title: labels.get(column.property), scale: scaleFor(result.rows, column), isNumber: isNumeric(column.datatype) }))]}>
        {#each result.rows as row, i (row.object)}
          {const nameField = $derived(canEdit && nameColumn ? row.cells.get(nameColumn.property)?.field : undefined)}
          <!-- The name does not need a column of its own. The user changes it in the first column. -->
          <tr><th scope="row">{#if nameField?.kind === 'value'}{const problemText = $derived(entered.problems.get(cellKey(row, nameColumn)))}<input class={['cell', textAt(row, nameColumn) !== table.textOf(nameField) && 'changed']} aria-label={`${labels.get(nameColumn.property)} of row ${i + 1}`} aria-invalid={Boolean(problemText)} aria-describedby={problemText ? `note-${i}-name` : undefined}
              value={textAt(row, nameColumn)} oninput={(event) => enter(cellKey(row, nameColumn), event.currentTarget.value)} onpaste={(event) => paste(event, result, [nameColumn, ...columns], i, 0)} />
              {#if problemText}<small class="missing cell-note" id={`note-${i}-name`}>{problemText}</small>{/if}
            {:else}<ObjectLink {selection} object={nameOf(result, row)} />{/if}</th>{#if result.hasTypes}<td>{terms.mode === 'cim' ? localName(row.type) : readable(row.type)}</td>{/if}
            {#each columns as column, j (column.property)}
              {const field = $derived(row.cells.get(column.property)?.field)}
              {const key = $derived(cellKey(row, column))}
              {const problemText = $derived(entered.problems.get(key))}
              {const change = $derived(field && canEdit && !problemText ? largeChange(field.before[0]?.value, textAt(row, column), column.datatype) : '')}
              <td class={{ number: isNumeric(column.datatype) }}>{#if !field}<span class="quiet">–</span>
                {:else if !canEdit || field.kind === 'fixed'}<Values values={field.before} property={column.property} names={result.names} {selection} scale={scaleFor(result.rows, column)} />
                {:else if field.kind === 'link'}<LinkCell id={`cell-${i}-${j}`} label={`${labels.get(column.property)} of row ${i + 1}`} text={textAt(row, column)} isMany={field.isMany} isChanged={textAt(row, column) !== table.textOf(field)} problem={problemText}
                  nameOf={(iri) => (selected.get(iri) ?? result.names.get(iri))?.name || (selected.get(iri) ?? result.names.get(iri))?.label || ''} find={findFor(result, field)} onpaste={(event) => paste(event, result, columns, i, j)}
                  onchange={(text, object) => { if (object) selected = new Map([...selected, [object.iri, object]]); enter(key, text) }} />
                {:else}<input class={['cell', textAt(row, column) !== table.textOf(field) && 'changed']} aria-label={`${labels.get(column.property)} of row ${i + 1}`} aria-invalid={Boolean(problemText)} aria-describedby={problemText || change ? `note-${i}-${j}` : undefined}
                  list={field.kind === 'choice' ? `choices-${j}` : field.datatype.endsWith('#boolean') ? 'choices-boolean' : undefined} value={textAt(row, column)} oninput={(event) => enter(key, event.currentTarget.value)} onpaste={(event) => paste(event, result, columns, i, j)} />{/if}
                {#if problemText}<small class="missing cell-note" id={`note-${i}-${j}`}>{problemText}</small>{:else if change}<small class="outdated cell-note" id={`note-${i}-${j}`}>▲ large change: {change}, before {field.before[0].value}</small>{/if}</td>
            {/each}</tr>
        {/each}
      </Table>
      {#each columns as column, j (column.property)}{#if column.kind === 'choice'}<datalist id={`choices-${j}`}>{#each result.choices.get(column.range) ?? [] as value (value)}<option value={choiceName(value)}></option>{/each}</datalist>{/if}{/each}
      <datalist id="choices-boolean"><option value="true"></option><option value="false"></option></datalist>
      {#if texts.size}<p class="quiet">Add or cancel your inputs to see a different page.</p>{:else}
        <nav class="pages" aria-label="Pages of the table">
          {#if page > 0}<a href={link({ page: page > 1 ? page - 1 : '' })}>Previous page</a>{/if}
          {#if (page + 1) * ROWS < result.objects.length}<a href={link({ page: page + 1 })}>Next page</a>{/if}
        </nav>{/if}
    {/if}
  {/snippet}
</Loader>
