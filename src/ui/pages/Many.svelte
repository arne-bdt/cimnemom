<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Search } from 'carbon-components-svelte'
  import { query } from '../lib/api.js'
  import { sendChanges } from '../lib/changes.js'
  import * as edit from '../lib/edit.js'
  import { save } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { ROWS, allObjectsQuery, propertiesQuery, readProperties, readSearch, searchQuery } from '../lib/objects.js'
  import { localName } from '@cimnemom/cim'
  import { isEdit, readAuthor } from '../lib/session.js'
  import { inParallel } from '../lib/shapes.js'
  import * as table from '../lib/table.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Problem from '../parts/Problem.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate, reload } = $props()
  const MAX_COLUMNS = 8

  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  const canEdit = $derived(isEdit(selection))
  let texts = $state.raw(new Map())
  let chosen = $state.raw(null)
  let search = $state('')
  // A reload gives a new selection with the same content. The text of the user must stay.
  const searched = $derived(selection.search)
  $effect(() => { search = searched })
  let task = $state('')
  let problem = $state.raw(null)
  let notes = $state.raw([])
  let ready = $state('')
  let pending = $state.raw(null)
  const link = (change) => model.writeSelection({ ...selection, ...change })

  const load = $derived.by(() => {
    const [now, wanted, pageNow] = [data, selection, page]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report: { models }, classes, graphs, ask } = context
      const type = wanted.type
      const targets = edit.targetsFor(models, classes, type)
      const homes = targets.map((item) => item.data)
      if (!homes.length) return { context, isEmpty: true }
      const version = new URLSearchParams(model.versionParameters(wanted.at))
      const all = wanted.search ? readSearch(await ask(searchQuery(wanted.search, graphs, classes, type)), classes).objects.map((object) => object.iri)
        : (await ask(allObjectsQuery(type, [...new Set(targets.map((item) => item.graph))], classes, table.MAX_ROWS + 1))).filter((row) => row.object).map((row) => row.object.value)
      const objects = all.slice(0, table.MAX_ROWS)
      const fields = edit.readFields(await query(now.base, version, edit.fieldsQuery(edit.classesOf(classes, type)), signal))
      const settings = { type, homes, models, fields, classes }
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
      const [choices, propertyRows, names] = await Promise.all([readChoices(columns),
        columns.length ? query(now.base, version, propertiesQuery(columns.map((column) => column.property)), signal) : [], readNames(context, links)])
      return { context, objects, isComplete: all.length <= table.MAX_ROWS, rows, columns, choices, names, info: readProperties(propertyRows), readRows, readChoices }
    }
  })

  const visible = (columns) => chosen ? columns.filter((column) => chosen.has(column.property)) : columns.filter((column) => column.count && column.kind !== 'fixed').slice(0, MAX_COLUMNS)
  const cellKey = (row, column) => `${row.object} ${column.property}`
  const textAt = (row, column) => texts.get(cellKey(row, column)) ?? table.textOf(row.cells.get(column.property).field)
  const enter = (key, value) => { texts = new Map([...texts, [key, value]]); ready = '' }
  function paste(event, result, columns, row, column) {
    const text = event.clipboardData?.getData('text/plain') ?? ''
    // The browser pastes one value itself.
    if (!/[\t\n]/.test(text.replace(/\r?\n$/, ''))) return
    event.preventDefault()
    texts = new Map([...texts, ...table.pasteCells(text, result.rows, columns, row, column)])
    ready = ''
  }

  async function run(text, action) {
    task = text
    problem = null
    ready = ''
    try {
      await action()
    } catch (error) {
      problem = error.code === 'precondition_failed' ? new Error('The data changed after you opened this table, for example in a different window. The page shows the newest data now.') : error
      if (error.code === 'precondition_failed') reload()
    }
    task = ''
  }
  const apply = (result, changes) => run('Apply', async () => {
    const count = new Set(changes.map((change) => change.subject)).size
    await sendChanges(data.base, selection.at.slice('branch='.length), changes, { author: readAuthor(), message: `Change ${count} objects of the type ${localName(selection.type)}`, expected: result.context.report.commit })
    texts = new Map()
    pending = null
    ready = `${count.toLocaleString('en')} objects have new values.`
    reload()
  })
  const exportCsv = (result) => run('Export', async () => {
    const rows = await result.readRows(result.objects)
    const columns = chosen ? visible(table.columnsOf(rows)) : table.columnsOf(rows).filter((column) => column.count)
    save(`${localName(selection.type)}.csv`, table.writeTable(rows, columns), 'text/csv')
    ready = result.isComplete ? `The file contains ${rows.length.toLocaleString('en')} objects.` : `The file contains only the first ${rows.length.toLocaleString('en')} objects. Search for a name to select fewer objects.`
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

<svelte:head><title>{localName(selection.type)} as a table – {selection.dataset} – cimnemom</title></svelte:head>
<svelte:window onbeforeunload={(event) => { if (texts.size) event.preventDefault() }} />

<h1>{localName(selection.type)} as a table</h1>
<p><a href={link({ view: 'objects', search: '', page: '' })}>List of the objects</a></p>
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<div aria-live="polite">
  {#if task}<InlineLoading description={`${task} …`} />{/if}
  {#if ready}<InlineNotification kind="success" lowContrast hideCloseButton focusOnOpen={false} title="Ready" subtitle={ready} />{/if}
</div>
{#if problem}<Problem error={problem} />{/if}

<Loader {load}>
  {#snippet children(result)}
    <Gaps report={result.context.report} {selection} />
    {#if result.isEmpty}
      <p>No profile in this context creates objects of this type.</p>
    {:else}
      {const columns = $derived(visible(result.columns))}
      {const entered = $derived(table.tableChanges(result.rows, texts, result.choices))}
      <form class="search" onsubmit={(event) => { event.preventDefault(); navigate({ search: search.trim(), page: '' }) }}>
        <Search bind:value={search} disabled={texts.size > 0} labelText="Search for a name" placeholder="Name, for example T1*" />
        <Button type="submit" size="field" disabled={texts.size > 0}>Search</Button>
      </form>
      <details class="selection"><summary>Columns: {columns.length} of {result.columns.length}</summary>
        <div class="choices">{#each result.columns as column (column.property)}<Checkbox labelText={column.name} checked={columns.includes(column)}
          on:check={(event) => { if (event.detail !== columns.includes(column)) chosen = new Set(event.detail ? [...columns.map((item) => item.property), column.property] : columns.map((item) => item.property).filter((item) => item !== column.property)) }} />{/each}</div>
      </details>
      <div class="row">
        {#if canEdit}
          <Button size="small" disabled={Boolean(task) || !entered.changes.length || entered.problems.size > 0} on:click={() => apply(result, entered.changes)}>Apply</Button>
          <Button size="small" kind="ghost" disabled={Boolean(task) || !texts.size} on:click={() => { texts = new Map() }}>Cancel</Button>
        {:else}<StartEdit {selection} {navigate} change={{}}>Edit the table</StartEdit>{/if}
        <Button size="small" kind="tertiary" disabled={Boolean(task) || !result.objects.length} on:click={() => exportCsv(result)}>Export as CSV</Button>
        {#if canEdit}<label class="bx--btn bx--btn--tertiary bx--btn--sm picker" for="csv" aria-disabled={Boolean(task)}>Import a CSV file</label>
          <input class="hidden" id="csv" type="file" accept=".csv,.txt" disabled={Boolean(task) || texts.size > 0} onchange={(event) => importCsv(event, result)} />{/if}
      </div>
      {#if notes.length}<section class="problem" role="alert"><h2>The file was not imported</h2><ul>{#each notes as note}<li>{note}</li>{/each}</ul></section>{/if}
      {#if pending}
        <section class="problem"><h2>{pending.name}</h2>
          {#if pending.count}<p>This file changes {pending.count.toLocaleString('en')} objects. An empty cell deletes a value.</p><Button size="small" disabled={Boolean(task)} on:click={() => apply(result, pending.changes)}>Apply the file</Button>{:else}<p>This file contains no new values.</p>{/if}
          <Button size="small" kind="ghost" on:click={() => { pending = null }}>Close</Button></section>
      {/if}
      {#if entered.problems.size}<p class="missing" role="alert">{entered.problems.size} cells have an incorrect value: {[...new Set(entered.problems.values())].join(' ')}</p>{/if}
      <p role="status">{result.isComplete ? '' : 'More than '}{result.objects.length.toLocaleString('en')} objects. This is page {page + 1} of {Math.max(1, Math.ceil(result.objects.length / ROWS))}.</p>
      <Table label="Objects as a table" columns={['Object', ...columns.map((column) => `${column.name}${result.info.get(column.property)?.unit ? ` in ${result.info.get(column.property).unit}` : ''}`)]}>
        {#each result.rows as row, i (row.object)}
          <tr><th scope="row"><ObjectLink {selection} object={{ iri: row.object, name: row.sections[0].fields.find((field) => field.name === 'IdentifiedObject.name')?.before[0]?.value }} /></th>
            {#each columns as column, j (column.property)}
              {const field = $derived(row.cells.get(column.property)?.field)}
              {const key = $derived(cellKey(row, column))}
              <td>{#if !field}<span class="quiet">–</span>
                {:else if !canEdit || field.kind === 'fixed'}{field.kind === 'link' ? field.before.map((value) => result.names.get(value.value)?.name || value.value).join(', ') : table.textOf(field)}
                {:else}<input class={['cell', textAt(row, column) !== table.textOf(field) && 'changed']} aria-label={`${column.name} of row ${i + 1}`} aria-invalid={entered.problems.has(key)} title={entered.problems.get(key) ?? (field.kind === 'link' ? field.before.map((value) => result.names.get(value.value)?.name ?? '').join(', ') : '')}
                  list={field.kind === 'choice' ? `choices-${j}` : field.datatype.endsWith('#boolean') ? 'choices-boolean' : undefined} value={textAt(row, column)} oninput={(event) => enter(key, event.currentTarget.value)} onpaste={(event) => paste(event, result, columns, i, j)} />{/if}</td>
            {/each}</tr>
        {/each}
      </Table>
      {#each columns as column, j (column.property)}{#if column.kind === 'choice'}<datalist id={`choices-${j}`}>{#each result.choices.get(column.range) ?? [] as value (value)}<option value={localName(value).replace(/^.*\./, '')}></option>{/each}</datalist>{/if}{/each}
      <datalist id="choices-boolean"><option value="true"></option><option value="false"></option></datalist>
      {#if texts.size}<p class="quiet">Apply or cancel your inputs to see a different page.</p>{:else}
        <nav class="pages" aria-label="Pages of the table">
          {#if page > 0}<a href={link({ page: page > 1 ? page - 1 : '' })}>Previous page</a>{/if}
          {#if (page + 1) * ROWS < result.objects.length}<a href={link({ page: page + 1 })}>Next page</a>{/if}
        </nav>{/if}
    {/if}
  {/snippet}
</Loader>
