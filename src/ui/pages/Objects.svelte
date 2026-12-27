<script>
  import { Button, Checkbox, Search, Select, SelectItem } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import * as edit from '../lib/edit.js'
  import { query } from '../lib/api.js'
  import { keyProperties } from '../lib/keys.js'
  import { counted, namesOfProperties, readable } from '../lib/names.js'
  import * as external from '../lib/externalnames.js'
  import { ROWS, cellsQuery, identifier, objectsQuery, allTypes, readCells, readSearch, readSources, readTypes, searchQuery, typesQuery } from '../lib/objects.js'
  import { COLUMNS, settingOf } from '../lib/settings.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { isNumeric, scaleOf } from '../lib/units.js'
  import { localName, profileOf } from '@cimnemom/cim'
  import { openContext, readNames } from '../lib/view.js'
  import Columns from '../parts/Columns.svelte'
  import ContextForm from '../parts/ContextForm.svelte'
  import Copy from '../parts/Copy.svelte'
  import DataViews from '../parts/DataViews.svelte'
  import Profile from '../parts/Profile.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, settings } = $props()
  const terms = useTerms()
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  /** The columns do not depend on the other settings. Thus only a new selection of columns reads the data again. */
  const own = $derived(JSON.stringify(settingOf(settings.list, COLUMNS).value[selection.type] ?? null))

  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  let entered = $state('')
  // A reload gives a new selection with the same content. The text of the user must stay.
  const searched = $derived(selection.search)
  $effect(() => { entered = searched })
  let filter = $state('')
  let isUsed = $state(false)
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const profiles = (graphs) => graphs.map((graph) => `${profileOf(graph)}${graph.startsWith('cgmes:model:') ? '' : ` (${graph.split(':')[1]})`}`).join(', ')

  const load = $derived.by(() => {
    const [now, wanted, pageNow, chosen] = [data, selection, page, JSON.parse(own)]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report, classes, graphs, ask } = context
      if (!graphs.length) return { report, mode: 'empty' }
      if (wanted.search) {
        const iri = identifier(wanted.search)
        if (iri) {
          const found = await readNames(context, [iri])
          return { report, mode: 'search', objects: [...found.values()], isComplete: true }
        }
        const [rows, others] = await Promise.all([ask(searchQuery(wanted.search, graphs, classes, wanted.type)), ask(external.findQuery(wanted.search, graphs))])
        const result = readSearch(rows, classes)
        const found = external.readFound(others)
        const more = await readNames(context, [...found.keys()].filter((object) => !result.objects.some(({ iri }) => iri === object)))
        return { report, mode: 'search', found, isComplete: result.isComplete && others.length < external.LIMIT,
          objects: [...[...more.values()].filter((object) => !wanted.type || object.type === wanted.type), ...result.objects] }
      }
      const types = allTypes(readTypes(await ask(typesQuery(graphs)), classes), classes)
      if (wanted.type) {
        const type = types.find((item) => item.type === wanted.type)
        if (!type?.count) return { report, mode: 'type' }
        const [sort, isDown] = [wanted.sort.replace(/^-/, ''), wanted.sort.startsWith('-')]
        const [found, fieldRows] = await Promise.all([ask(objectsQuery(type, classes, pageNow, { sort, isDown, all: graphs })),
          query(now.base, new URLSearchParams(model.versionParameters(wanted.at)), edit.fieldsQuery(edit.classesOf(classes, type.type)), signal)])
        const rows = found.filter((row) => row.object)
        const profileFields = edit.readFields(fieldRows)
        const fields = new Map([...profileFields.values()].flatMap((profile) => [...profile]))
        const all = [...fields.keys()].filter((property) => !/\.(name|description|mRID)$/.test(property)).sort((a, b) => localName(a).localeCompare(localName(b), 'en'))
        const columns = chosen ? all.filter((property) => chosen.includes(property)) : keyProperties(all)
        const objects = rows.slice(0, ROWS).map((row) => ({ iri: row.object.value, name: row.name?.value ?? '', description: row.description?.value ?? '', type: type.type }))
        const cellRows = objects.length && columns.length ? await ask(cellsQuery(objects.map(({ iri }) => iri), columns, graphs)) : []
        const cells = readCells(cellRows, type.graphs)
        const targets = [...new Set([...cells.values()].flat().filter((value) => value.type === 'uri' && /^urn:uuid:/i.test(value.value)).map(({ value }) => value))]
        const nameless = objects.filter((object) => !object.name).map(({ iri }) => iri)
        const names = await readNames(context, [...targets, ...nameless])
        await terms.load(columns)
        return { report, mode: 'type', type, hasMore: rows.length > ROWS, fields, all, columns, sources: readSources(cellRows, type.graphs, profileFields), cells, names, objects: objects.map((object) => object.name ? object : { ...object, label: names.get(object.iri)?.label }) }
      }
      await terms.load(types.map((item) => item.type))
      return { report, mode: 'types', types }
    }
  })
  const isShown = (item) => (!selection.profile || [...item.creators, ...item.describers].includes(selection.profile)) && (!isUsed || item.count) && `${item.name} ${readable(item.type)}`.toLowerCase().includes(filter.trim().toLowerCase())
  const scales = (result, property) => scaleOf(result.objects.flatMap((object) => (result.cells.get(`${object.iri} ${property}`) ?? []).map(({ value }) => value)), terms.get(property)?.unit)
  const changeSort = (name, isDown) => navigate({ sort: `${isDown ? '-' : ''}${name}`, page: '' })
  const search = (event) => {
    event.preventDefault()
    navigate({ search: entered.trim(), page: '' })
  }
</script>

<svelte:head><title>{selection.type ? titleOf(selection.type) : 'Data'} – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet typeTable(types, label)}
  <Table {label} columns={['Type', 'Profile', 'Objects', 'Description']}>
    {#each types as item (item.type)}
      <tr><th scope="row"><a href={link({ type: item.type, page: '' })}>{titleOf(item.type)}</a></th><td><Profile of={item.creators} /><Profile of={item.describers} isQuiet /></td><td class="number">{item.count.toLocaleString('en')}</td>
        <td class="text"><div class="short">{terms.get(item.type)?.comment ?? ''}</div></td></tr>
    {/each}
  </Table>
{/snippet}

{#snippet columnHeader({ property, title, scale, source })}<Term iri={property} name={title} unit={scale.text} profile={source} />{/snippet}

{#if selection.type || selection.search}<nav class="path" aria-label="Path"><ol><li><a href={link({ type: '', search: '', page: '', sort: '' })}>All types</a></li></ol></nav>{/if}
<div class="title-line"><h1>{selection.type ? titleOf(selection.type) : selection.search ? 'Search' : 'Data'}</h1>{#if selection.type}<Term iri={selection.type} isIcon />{/if}</div>
{#if !selection.type && !selection.search}<DataViews {selection} />{/if}
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<form class="search" onsubmit={search}>
  <Search bind:value={entered} labelText="Search for a name or an identifier" placeholder={selection.type ? 'Name, for example T1*' : 'Name or identifier, for example T1*'} on:clear={() => selection.search && navigate({ search: '', page: '' })} />
  <Button type="submit" size="field">Search</Button>
</form>

<div class="row"><StartEdit {selection} {navigate} change={{ ...model.NO_DETAILS, view: 'edit', type: selection.type }}>New {selection.type ? titleOf(selection.type) : 'object'}</StartEdit>
  {#if selection.type}<a href={link({ view: 'table', page: '' })}>Show as a table</a>{/if}</div>

<Loader {load}>
  {#snippet children(result)}
    <Gaps report={result.report} {selection} />
    {#if result.mode === 'empty'}
      <p>This selection contains no data. Select other authorities or a different scenario time above, or <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'files' })}>import files</a>.</p>
    {:else if result.mode === 'types'}
      <div class="filter"><Search size="sm" bind:value={filter} labelText="Filter the types" placeholder="Filter the types" />
        <Select size="sm" inline labelText="Profile" selected={selection.profile} on:update={(event) => event.detail !== selection.profile && navigate({ profile: event.detail })}><SelectItem value="" text="all" />{#each [...new Set(result.types.flatMap((item) => [...item.creators, ...item.describers]))].sort() as name (name)}<SelectItem value={name} text={name} />{/each}</Select>
        <Checkbox labelText="Only types with objects" bind:checked={isUsed} /></div>
      {const shown = $derived(result.types.filter(isShown))}
      <p role="status">{counted(shown.length, 'type')}, {shown.filter((item) => item.count).length} with objects. A gray keyword names a profile that only adds values to these objects.</p>
      {@render typeTable(shown.filter((item) => item.isCreated), 'Types')}
      {#if shown.some((item) => !item.isCreated)}
        <h2>Only described in this context</h2>
        <p>The profiles of this data give more values to these objects, but they do not create objects of these types.</p>
        {@render typeTable(shown.filter((item) => !item.isCreated), 'Types that are only described')}
      {/if}
    {:else if result.mode === 'search'}
      <p role="status">{result.objects.length === 0 ? 'No object was found. A search without a star finds the text at each position in the name. The search uses only the authorities and the scenario time above.' : `${Math.min(result.objects.length, 200)} of ${result.isComplete ? '' : 'more than '}${counted(result.objects.length, 'object')}.`}</p>
      {#if result.objects.length}
        <Table label="Objects that were found" columns={['Name', ...result.found?.size ? ['Name in other systems'] : [], 'Type', 'Profile', 'Identifier']}>
          {#each result.objects.slice(0, 200) as object (object.iri)}
            <tr><th scope="row"><ObjectLink {selection} {object} /></th>{#if result.found?.size}<td class="text">{(result.found.get(object.iri) ?? []).map((item) => `${item.system} ${item.name}`).join(', ')}</td>{/if}<td>{titleOf(object.type)}</td><td><Profile of={profileOf(object.graph)} /></td><td><Copy text={object.iri} /></td></tr>
          {/each}
        </Table>
      {/if}
    {:else if !result.type?.count}
      <p>This context contains no objects of this type.</p>
    {:else}
      <p role="status">{counted(result.type.count, 'object')} from {profiles(result.type.graphs)}. This is page {page + 1} of {Math.max(1, Math.ceil(result.type.count / ROWS))}.</p>
      {const names = $derived(namesOfProperties(result.all, terms.mode))}
      {const hasDescription = $derived(result.objects.some(({ name, description }) => description && description !== name))}
      <Columns type={selection.type} all={result.all} shown={result.columns} {names} {settings} />
      <Table label="Objects" sort={selection.sort.replace(/^-/, '')} isDown={selection.sort.startsWith('-')} onsort={changeSort}
        columns={[{ text: 'Name', sort: '' }, ...result.columns.map((property) => ({ header: columnHeader, property, source: result.sources.get(property), scale: scales(result, property), title: names.get(property),
          isNumber: isNumeric(result.fields.get(property).datatype), sort: result.fields.get(property).kind === 'value' ? property : undefined })), ...hasDescription ? [{ text: 'Description', sort: 'description' }] : [], 'Identifier']}>
        {#each result.objects as object (object.iri)}
          <tr><th scope="row"><ObjectLink {selection} {object} /></th>
            {#each result.columns as property (property)}<td class={{ number: isNumeric(result.fields.get(property).datatype) }}><Values values={result.cells.get(`${object.iri} ${property}`) ?? []} {property} names={result.names} {selection} scale={scales(result, property)} /></td>{/each}
            {#if hasDescription}<td class="text">{object.description}</td>{/if}<td><Copy text={object.iri} /></td></tr>
        {/each}
      </Table>
      <nav class="pages" aria-label="Pages of the table">
        {#if page > 0}<a href={link({ page: page > 1 ? page - 1 : '' })}>Previous page</a>{/if}
        {#if result.hasMore}<a href={link({ page: page + 1 })}>Next page</a>{/if}
      </nav>
    {/if}
  {/snippet}
</Loader>
