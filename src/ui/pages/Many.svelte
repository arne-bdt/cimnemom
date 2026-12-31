<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Search } from 'carbon-components-svelte'
  import { query } from '../lib/api.js'
  import { sendChanges } from '../lib/changes.js'
  import * as edit from '../lib/edit.js'
  import { withFirstData, withInformation } from '../lib/firstdata.js'
  import { limits } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import { keyProperties } from '../lib/keys.js'
  import { counted, choiceName, namesOfProperties, readable } from '../lib/names.js'
  import { findProposals, readContext } from '../lib/find.js'
  import { ROWS, allObjectsQuery, identifier, membersOf, readSearch, searchQuery } from '../lib/objects.js'
  import { loadProperties } from '../lib/references.js'
  import { COLUMNS, settingOf } from '../lib/settings.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { columnScale, isNumeric, largeChange } from '../lib/units.js'
  import { localName, profileOf, withSubclasses } from '@cimnemom/cim'
  import { isEdit, readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { inParallel } from '../lib/tasks.js'
  import { guard } from '../lib/unsaved.js'
  import * as table from '../lib/table.js'
  import { readNames } from '../lib/view.js'
  import { keyOf } from '../lib/views.js'
  import { keep } from '../lib/way.svelte.js'
  import Columns from '../parts/Columns.svelte'
  import CsvFiles from '../parts/CsvFiles.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import LinkCell from '../parts/LinkCell.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Pages from '../parts/Pages.svelte'
  import Problem from '../parts/Problem.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, reload, settings } = $props()
  const terms = useTerms()
  const title = $derived(terms.mode === 'cim' ? localName(selection.type) : readable(selection.type))
  const hasAllDigits = keep('hasAllDigits', false)
  const MAX_COLUMNS = 8

  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  const canEdit = $derived(isEdit(selection))
  let texts = $state.raw(new Map())
  // [impl->dsn~ui-unsaved~2]
  // The next page of the table keeps the input. A different time or authority does not, because the input is for the data of one context.
  $effect(() => guard(() => texts.size > 0, (next) => keyOf(next) === keyOf(selection)))
  let search = $state('')
  // A reload gives a new selection with the same content. The text of the user must stay.
  const searched = $derived(selection.search)
  $effect(() => { search = searched })
  const task = new Task(() => reload(), 'The data changed after you opened this table, for example in a different window. The page shows the newest data now.')
  const run = (text, action) => { ready = ''; return task.run(text, action) }
  let ready = $state('')
  const link = (change) => model.writeSelection({ ...selection, ...change })

  const load = $derived.by(() => {
    const [now, wanted, pageNow, isEditing] = [data, selection, page, canEdit]
    return async (signal) => {
      const shared = await readContext(now, wanted)
      const ask = (sparql) => query(now.base, shared.key, sparql, signal)
      const models = withFirstData(shared.report.models, now.entries, shared.classes)
      const context = { ...shared, ask, report: { ...shared.report, models } }
      const { classes, graphs } = context
      /** The export and the import start after this function. A new selection must not stop their requests. */
      const later = { ...context, ask: (sparql) => query(now.base, shared.key, sparql) }
      const known = context.types.find((item) => item.type === wanted.type)
      const { types } = membersOf(known ?? { type: wanted.type, graphs: [], parts: [] })
      const targets = [...new Set(types.flatMap((type) => edit.targetsFor(models, classes, type)))]
      const homes = targets.map((item) => item.data)
      const targetsOfUser = edit.changeable(models)
      /** The types of the objects that a user can make here */
      const kinds = withSubclasses(classes, wanted.type).filter((type) => edit.targetsFor(targetsOfUser, classes, type).length)
      if (!homes.length && !kinds.length) return { context, isEmpty: true }
      const version = new URLSearchParams(model.versionParameters(wanted.at))
      const most = limits().maxFound
      const isSearch = Boolean(known?.total && homes.length && wanted.search)
      const found = isSearch ? readSearch(await ask(searchQuery(wanted.search, graphs, classes, types, most)), classes, most) : null
      const all = !known?.total || !homes.length ? [] : isSearch ? found.objects.map((object) => object.iri)
        : (await ask(allObjectsQuery(types, [...new Set(targets.map((item) => item.graph))], classes, table.MAX_ROWS + 1))).filter((row) => row.object).map((row) => row.object.value)
      const objects = all.slice(0, table.MAX_ROWS)
      const fields = new Map()
      const settings = { types, homes, models, fields, classes, isEditing }
      const readFields = async (list) => {
        const open = list.filter((type) => !fields.has(type))
        if (!open.length) return
        const properties = await loadProperties(now.base, version, classes)
        const rows = await query(now.base, version, edit.fieldsQuery([...new Set(open.flatMap((type) => edit.classesOf(classes, type)))]))
        for (const [type, own] of edit.readFieldsOf(rows, classes, open, properties)) fields.set(type, own)
      }
      const patterns = new Map()
      /**
       * The row for a new object in one graph, or in each graph that can contain it.
       * It needs the properties of the type, thus the page reads them only for a CSV file.
       */
      const patternOf = (type, home) => patterns.get(`${type} ${home}`) ?? patterns.set(`${type} ${home}`, table.newRow(type, home, settings)).get(`${type} ${home}`)
      const readPatterns = async () => {
        await readFields(kinds)
        return new Map(kinds.map((type) => [type, edit.targetsFor(targetsOfUser, classes, type).map(({ data }) => patternOf(type, data))]))
      }
      if (objects.length) await readFields(types)
      const stored = [...new Set(models.map((item) => item.data))]
      /** Small queries, because one query for thousands of objects can be slower than the time limit. */
      const readRows = async (list, report) => {
        const blocks = []
        for (let start = 0; start < list.length; start += table.BLOCK) blocks.push(list.slice(start, start + table.BLOCK))
        const answers = await inParallel(blocks.map((block) => () => query(now.base, version, table.manyFactsQuery(block, stored))), (ready) => report?.(Math.min(list.length, ready * table.BLOCK)), 6)
        const failed = answers.find((answer) => answer.error)
        if (failed) throw failed.error
        return blocks.flatMap((block, i) => table.readRows(answers[i].value, { objects: block, ...settings }))
      }
      const rows = await readRows(objects.slice(pageNow * ROWS, (pageNow + 1) * ROWS))
      const columns = table.columnsOf(rows)
      const readChoices = async (list) => {
        const enumerations = [...new Set(list.filter((column) => column.kind === 'choice').map((column) => column.range))]
        const found = enumerations.length ? await query(now.base, version, edit.choicesQuery(enumerations)) : []
        return new Map(enumerations.map((name) => [name, found.filter((row) => row.enumeration.value === name).map((row) => row.choice.value).sort()]))
      }
      const links = [...new Set(rows.flatMap((row) => [...row.cells.values()].filter(({ field }) => field.kind === 'link').flatMap(({ field }) => field.before.map((value) => value.value))))]
      const [choices, names] = await Promise.all([readChoices(columns), readNames(context, [...links, ...rows.map((row) => row.object)])])
      await terms.load(columns.map((column) => column.property))
      return { context: later, hasTypes: types.length > 1, kinds, objects, absent: table.absentText({ shown: objects.length, all: all.length, isSearch, isCut: found?.isComplete === false }), rows, columns, choices, names, readRows, readChoices, readPatterns, patternOf, fields }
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
    return hasAllDigits.value ? { ...scale, decimals: null } : scale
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
    return readSearch(await query(data.base, result.context.key, searchQuery(text, result.context.graphs, result.context.classes, types, 50), signal), result.context.classes, 50).objects.slice(0, 8).map((object) => ({ object }))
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
    await send(result, changes, `Change ${counted(count, 'object')} of the type ${localName(selection.type)}`)
    ready = `${counted(count, 'object has', 'objects have')} new values in your copy. Other users see them after you save your changes.`
  })
  async function send(result, changes, message, rule = '') {
    const [version, sent] = [new URLSearchParams(model.versionParameters(selection.at)), texts]
    await sendChanges(data.base, selection.at.slice('branch='.length), await withInformation(data.base, version, changes, result.context.report.models), { author: readAuthor(), message, expected: result.context.report.commit, rule })
    // The user can enter more values during the request.
    texts = table.withoutSent(texts, sent)
    reload()
  }
  /** While the user examines a file, the page shows only the preview. */
  let isPreview = $state(false)
</script>

<svelte:head><title>{title} as a table – {selection.dataset} – cimnemom</title></svelte:head>
<svelte:window onbeforeunload={(event) => { if (texts.size) event.preventDefault() }} />

{#snippet columnHeader({ property, title, scale, source })}<Term iri={property} name={title} unit={scale.text} profile={source} />{/snippet}

<nav class="path" aria-label="Path"><ol><li><a href={link({ view: 'objects', type: '', search: '', page: '' })}>All types</a></li><li><a href={link({ view: 'objects', search: '', page: '' })}>{title}</a></li></ol></nav>
<h1>{title}</h1>
<div aria-live="polite">
  {#if task.text}<InlineLoading description={`${task.text} …`} />{/if}
  {#if ready}<InlineNotification kind="success" lowContrast hideCloseButton focusOnOpen={false} title="Ready" subtitle={ready} />{/if}
</div>
{#if task.problem}<Problem error={task.problem} />{/if}

<Loader {load} title="The table did not load">
  {#snippet children(result, isLoading)}
    <Gaps report={result.context.report} {selection} />
    {#if result.isEmpty}
      <p>No profile in this context creates objects of this type.</p>
    {:else}
      {const columns = $derived(visible(result.columns))}
      {const labels = $derived(namesOfProperties(result.columns.map((column) => column.property), terms.mode))}
      {const nameColumn = $derived(result.columns.find((column) => column.name === 'IdentifiedObject.name' && column.kind === 'value' && !columns.includes(column)))}
      {const entered = $derived(table.tableChanges(result.rows, texts, result.choices))}
      {#if !isPreview}
      <div class="filter">
        <!-- The component keeps the key Enter for itself, thus a form would not get it. -->
        <Search size="sm" bind:value={search} disabled={texts.size > 0} labelText="Filter by name" placeholder="Filter by name, for example T1*" on:search={() => navigate({ search: search.trim(), page: '' })} on:clear={() => selection.search && navigate({ search: '', page: '' })} />
      </div>
      <div class="row list-line"><span role="status">{result.absent ? 'More than ' : ''}{counted(result.objects.length, 'object')}</span>
        {#if canEdit}
          <Button size="small" disabled={Boolean(task.text) || isLoading || !entered.changes.length || entered.problems.size > 0} on:click={() => apply(result, entered.changes)}>Add to your changes</Button>
          <Button size="small" kind="ghost" disabled={Boolean(task.text) || !texts.size} on:click={() => { texts = new Map() }}>Cancel</Button>
          {#if entered.problems.size}<p class="reason missing" role="alert">{counted(entered.problems.size, 'cell has', 'cells have')} an incorrect value. <button type="button" class="plain" onclick={goToProblem}>Go to the first one</button></p>
          {:else if !entered.changes.length}<p class="reason" role="status">No changes</p>{/if}
        {:else}<StartEdit {selection} {navigate} change={{}}>Edit<span class="hidden">{' '}the table</span></StartEdit>{/if}
        {#if !canEdit && columns.some((column) => isNumeric(column.datatype))}<Checkbox labelText="All digits" bind:checked={hasAllDigits.value} />{/if}
        <Columns type={selection.type} all={result.columns.map((column) => column.property)} shown={columns.map((column) => column.property)} names={labels} {settings} />
      </div>
      {/if}
      <CsvFiles {selection} {data} {result} {task} {canEdit} columns={chosen ? visible : null} isBlocked={texts.size > 0 || isLoading} bind:isPreview onready={(text) => { ready = text }} {run} {send} />
      {#if isPreview}<!-- The preview replaces the table. -->
      {:else if !result.objects.length}
        <p>{selection.search ? `No object found for "${selection.search}".` : 'No objects of this type in this context.'} To add many objects, save the empty file, fill it in a spreadsheet, and import it.</p>
        <AbsentAuthorities {selection} entries={data.entries} />
      {:else}

      {#if result.absent}<p class="problem">{result.absent}</p>{/if}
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
                  list={field.kind === 'choice' || field.kind === 'property' ? `choices-${j}` : field.datatype.endsWith('#boolean') ? 'choices-boolean' : undefined} value={textAt(row, column)} oninput={(event) => enter(key, event.currentTarget.value)} onpaste={(event) => paste(event, result, columns, i, j)} />{/if}
                {#if problemText}<small class="missing cell-note" id={`note-${i}-${j}`}>{problemText}</small>{:else if change}<small class="outdated cell-note" id={`note-${i}-${j}`}>▲ large change: {change}, before {field.before[0].value}</small>{/if}</td>
            {/each}</tr>
        {/each}
      </Table>
      {#each columns as column, j (column.property)}{#if column.kind === 'choice'}<datalist id={`choices-${j}`}>{#each result.choices.get(column.range) ?? [] as value (value)}<option value={choiceName(value)}></option>{/each}</datalist>{:else if column.kind === 'property'}<datalist id={`choices-${j}`}>{#each column.options as item (item.property)}<option value={item.short}></option>{/each}</datalist>{/if}{/each}
      <datalist id="choices-boolean"><option value="true"></option><option value="false"></option></datalist>
      {#if texts.size}<p class="quiet">Add or cancel your changes to see a different page.</p>{:else}
        <Pages {page} size={ROWS} count={result.objects.length} unit="object" link={(number) => link({ page: number || '' })} />{/if}
      {/if}
    {/if}
  {/snippet}
</Loader>
