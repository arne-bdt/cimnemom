<script>
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import { localName, profileOf } from '@cimnemom/cim'
  import * as table from '../lib/changetable.js'
  import { readVisible } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { dataText } from '../lib/places.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { largeChange, showNumber } from '../lib/units.js'
  import ObjectLink from './ObjectLink.svelte'
  import Pages from './Pages.svelte'
  import Profile from './Profile.svelte'
  import Table from './Table.svelte'
  import Term from './Term.svelte'
  import Values from './Values.svelte'
  /**
   * The table of all changes: of a commit, of a branch, of unsaved work, and of an undo.
   * The tags of the design items are in the files changetable.js and changes.js.
   * @param result    the changes from describeChanges
   * @param versions  { before, after }: the versions for the links, for example "commit=...". An empty text means the version of the page.
   * @param isPartial the user cannot see all changes
   * @param fact      a snippet with one more fact beside the number of the objects
   * @param action    a snippet for the last column. It gets the object.
   */
  let { selection, result, navigate, versions = {}, isPartial = false, fact, action } = $props()
  const terms = useTerms()
  const filter = $derived(table.filterOf(selection))
  const objects = $derived(table.joinMoves(result.objects))
  const choices = $derived(table.choicesOf(objects, result.places, terms.mode))
  const measures = $derived(table.measuresOf(objects, (property) => terms.get(property)))
  const found = $derived(table.filterObjects(objects, filter))
  const allRows = $derived(table.rowsOf(found, filter.property))
  const columns = $derived(table.columnsOf(allRows, measures))
  const rows = $derived(table.sortRows(allRows, filter, (property) => choices.names.get(property) ?? 'Type', columns.canSort))
  /** The address can contain a page that does not exist any more. */
  const page = $derived(Math.max(0, Math.min(filter.page, Math.ceil(rows.length / table.ROWS) - 1)))
  const visible = $derived(rows.slice(page * table.ROWS, (page + 1) * table.ROWS))
  const lines = $derived(table.linesOf(found, result.places, terms.mode))
  const totals = $derived(table.totalsOf(found, measures))
  const deleted = $derived(table.deletedText(found, result.places))
  const isOneData = $derived(new Set(found.map(({ graph }) => graph)).size < 2)
  const hasPlaces = $derived(new Set([...new Set(allRows.map(({ object }) => object.graph))].map(placeText)).size > 1)
  const LINES = 5
  let isAllLines = $state(false)

  /** The authority and the times. The profile is next to the property. */
  function placeText(graph) {
    const place = result.places.get(graph)
    return [place.authority, place.applies && model.showPeriod(place.applies)].filter(Boolean).join(', ')
  }
  const select = (change) => navigate({ ...change, page: '' })
  /** For the difference, the largest one is the usual question. */
  const changeSort = (name, isDown) => select({ sort: `${(name === 'difference' && filter.sort !== name ? true : isDown) ? '-' : ''}${name}` })

  // The search waits until the user stops to write.
  let searched = $state('')
  let timer
  // A reload gives a new selection with the same content. The text of the user must stay.
  const wanted = $derived(selection.search)
  $effect(() => { searched = wanted })
  const search = (value) => {
    searched = value
    clearTimeout(timer)
    timer = setTimeout(() => navigate({ search: value, page: '' }, true), 300)
  }
  $effect(() => () => clearTimeout(timer))

  let open = $state.raw(new Set())
  const toggle = (key) => { open = new Set(open.has(key) ? [...open].filter((item) => item !== key) : [...open, key]) }

  /** The names that only the visible rows need */
  let more = $state.raw(new Map())
  let isReady = $state(false)
  $effect(() => {
    const [content, shown] = [result, visible]
    const values = shown.flatMap((row) => [...row.before, ...row.after, ...row.property || !open.has(row.key) ? [] : row.object.properties.flatMap(({ before, after }) => [...before, ...after])])
    const request = new AbortController()
    isReady = false
    readVisible(content, values, shown.map((row) => row.object), request.signal).then((names) => { if (!request.signal.aborted) more = names }, () => {})
      .finally(() => { if (!request.signal.aborted) isReady = true })
    return () => request.abort()
  })
  const names = $derived(new Map([...result.names, ...more]))
  /** Before the names are there, a link must not look like a link to a missing object. */
  const namesFor = (values) => isReady || values.every(({ type, value }) => type !== 'uri' || names.has(value)) ? names : new Map([...values.map(({ value }) => [value, { iri: value, name: '…' }]), ...names])
  const objectOf = (object) => ({ ...object, ...more.get(object.iri), name: object.name })
  function selectionOf(graph, side) {
    const at = versions[side] || selection.at
    return { ...selection, ...model.NO_DETAILS, ...model.contextOf(result.entries, graph), at, into: at === selection.at ? selection.into : '' }
  }
  const typeText = (object) => !object.type ? '' : terms.mode === 'cim' ? localName(object.type) : readable(object.type)
  const width = $derived(5 + hasPlaces + (columns.hasDifference ? 1 : 0) + columns.hasUnits + Boolean(action))
</script>

{#snippet header(text)}{text}{columns.unit ? ` in ${columns.unit}` : ''}{/snippet}
{#snippet before()}{@render header('Before')}{/snippet}
{#snippet after()}{@render header('After')}{/snippet}
{#snippet difference()}{@render header('Difference')}{/snippet}
{#snippet mark(row)}{const large = $derived(largeChange(row.before[0]?.value, row.after[0]?.value, row.after[0]?.datatype))}{#if large}<small class="outdated cell-note">▲ {large}</small>{/if}{/snippet}
{#snippet choice(label, name, list)}
  {#if list.length > 1 || filter[name]}
    <Select size="sm" labelText={label} selected={filter[name]} on:update={(event) => event.detail !== filter[name] && select({ [name]: event.detail })}>
      <SelectItem value="" text="All" />
      {#each list as { value, text } (value)}<SelectItem {value} {text} />{/each}
    </Select>
  {/if}
{/snippet}
{#snippet values(row, side)}
  {const measure = $derived(measures.get(row.property))}
  {#if table.isType(row.property)}{row[side].map(({ value }) => terms.mode === 'cim' ? localName(value) : readable(value)).join(', ') || '–'}
  {:else}<Values values={row[side]} property={row.property} names={namesFor(row[side])} scale={measure.scale} selection={selectionOf(row.object.graph, side)} />{/if}
{/snippet}

<div class="changes">
  <p><strong>{counted(new Set(found.map(({ iri }) => iri)).size, 'object')} changed{table.isFiltered(filter) ? ' in this selection' : ''}.</strong>
    {@render fact?.()}
    {#if isPartial}The numbers contain only the data that you can see.{/if}</p>
  <ul class="facts-list">
    {#if deleted}<li>{deleted}</li>{/if}
    {#each isAllLines ? lines : lines.slice(0, LINES) as line (`${line.data} ${line.text}`)}<li>{line.data}: {line.text}. {#if line.period}<span class="quiet">The data applies {line.period}.</span>{/if}</li>{/each}
    {#if lines.length > LINES && !isAllLines}<li><button type="button" class="plain" onclick={() => { isAllLines = true }}>Show {lines.length - LINES} more</button></li>{/if}
    {#if totals.length > table.MAX_TOTALS}<li>There are {totals.length} totals. Select the data or a property to see them.</li>
    {:else}
      {#each totals as total (total.key)}
        {const measure = $derived(measures.get(total.property))}
        <li>{choices.names.get(total.property)}{isOneData ? '' : `, ${dataText(result.places.get(total.graph))}${lines.length < new Set(found.map(({ graph }) => graph)).size ? `, ${model.showPeriod(result.places.get(total.graph).applies ?? {})}` : ''}`}: {table.spanText(total, measure)} in total.{#if total.largest}{' '}Largest change: {table.nameOf(total.largest.object)}, {table.spanText(total.largest, measure)}.{/if}</li>
      {/each}
    {/if}
  </ul>
  {#if objects.length > 1}
    <div class="row filters">
      {@render choice('Data', 'graph', choices.data)}
      {@render choice('Type', 'type', choices.types)}
      {@render choice('Property', 'property', choices.properties)}
      {@render choice('Change', 'state', choices.states)}
      <div class="bx--form-item"><label class="bx--label" for="change-name">Name</label><input id="change-name" class="bx--text-input bx--text-input--sm" type="search" value={searched} oninput={(event) => search(event.currentTarget.value)} /></div>
      {#if table.isFiltered(filter)}<Button size="small" kind="ghost" on:click={() => { clearTimeout(timer); select({ graph: '', type: '', property: '', state: '', search: '' }) }}>Clear filters</Button>{/if}
    </div>
  {/if}
  {#if rows.length}
    <Table label="Changes" sort={filter.sort || 'object'} isDown={filter.isDown} onsort={changeSort} columns={[{ text: 'Object', sort: 'object' }, { text: 'Type', sort: 'type' }, { text: 'Property', sort: 'property' }, ...hasPlaces ? ['Data'] : [], ...columns.hasUnits ? ['Unit'] : [],
      { header: before, title: 'the value before', isNumber: columns.isNumber, sort: columns.canSort ? 'before' : undefined }, { header: after, title: 'the value after', isNumber: columns.isNumber, sort: columns.canSort ? 'after' : undefined },
      ...columns.hasDifference ? [{ header: difference, title: 'the size of the difference', isNumber: true, sort: columns.canSort ? 'difference' : undefined }] : [], ...action ? ['Action'] : []]}>
      {#each visible as row, i (row.key)}
        {const { object, property } = $derived(row)}
        {const measure = $derived(measures.get(property))}
        {const isOpen = $derived(open.has(row.key))}
        {const isSame = $derived(visible[i - 1]?.object.iri === object.iri)}
        <tr>
          <th scope="row"><ObjectLink selection={selectionOf(object.graph, object.side)} object={objectOf(object)} /></th>
          <td>{typeText(object)}</td>
          {#if property}
            <td>{#if table.isType(property)}Type{:else}<Term iri={property} name={choices.names.get(property)} />{/if}<Profile of={profileOf(object.graph)} />{#if object.state !== 'changed' && object.state !== 'moved'} <span class="quiet">{table.stateText(object)}</span>{/if}</td>
            {#if hasPlaces}<td>{placeText(object.graph)}</td>{/if}
            {#if columns.hasUnits}<td>{measure.scale.text}</td>{/if}
            <td class={columns.isNumber ? 'number' : 'text'}>{@render values(row, 'before')}</td><td class={columns.isNumber ? 'number' : 'text'}>{@render values(row, 'after')}</td>
            {#if columns.hasDifference}<td class="number">{measure.isNumber && table.differenceOf(row) !== null ? showNumber(String(table.differenceOf(row)), measure.scale.shift) : ''}{@render mark(row)}</td>{/if}
          {:else}
            <td><strong>{table.stateText(object)}</strong><Profile of={profileOf(object.graph)} /></td>
            {#if hasPlaces}<td>{placeText(object.graph)}</td>{/if}
            <td colspan={2 + (columns.hasDifference ? 1 : 0) + columns.hasUnits}>{#if object.state === 'moved'}from {dataText(result.places.get(object.from))}{:else if table.valuesOf(object).length}<button type="button" class="plain" aria-expanded={isOpen} onclick={() => toggle(row.key)}>{isOpen ? 'Hide' : 'Show'} {counted(table.valuesOf(object).length, 'value')}<span class="hidden"> of {table.nameOf(object)}</span></button>{:else}<span class="quiet">no values</span>{/if}</td>
          {/if}
          {#if action}<td>{#if !isSame}{@render action(object)}{/if}</td>{/if}
        </tr>
        {#if isOpen && !property}
          <tr class="values"><td colspan={width + 1}><dl>
            {#each table.valuesOf(object) as item (item.property)}
              {const own = $derived(object.state === 'new' ? item.after : item.before)}
              <div><dt><Term iri={item.property} name={choices.names.get(item.property)} /></dt><dd><Values values={own} property={item.property} names={namesFor(own)} selection={selectionOf(object.graph, object.side)} /></dd></div>
            {/each}
          </dl></td></tr>
        {/if}
      {/each}
    </Table>
  {/if}
  {#if rows.length > table.ROWS}<Pages {page} size={table.ROWS} count={rows.length} open={(number) => navigate({ page: number ? String(number) : '' })} />
  {:else}<p role="status">{rows.length ? counted(rows.length, 'row') : 'No change agrees with this selection.'}</p>{/if}
</div>
