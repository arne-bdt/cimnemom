<script>
  import { Button, Checkbox, Search, Select, SelectItem } from 'carbon-components-svelte'
  import { cut, mayMove } from '../lib/cut.svelte.js'
  import { limits } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import * as edit from '../lib/edit.js'
  import { withFirstData } from '../lib/firstdata.js'
  import { query } from '../lib/api.js'
  import { keyProperties } from '../lib/keys.js'
  import { SELECT } from '../lib/movetexts.js'
  import { counted, namesOfProperties, readable } from '../lib/names.js'
  import * as external from '../lib/externalnames.js'
  import { findTypes, readContext } from '../lib/find.js'
  import { ROWS, cellsQuery, identifier, membersOf, objectsQuery, readCells, readSearch, readSources, searchQuery, usualTypes } from '../lib/objects.js'
  import { COLUMNS, settingOf } from '../lib/settings.js'
  import { useTerms } from '../lib/terms.svelte.js'
  import { columnScale, isNumeric } from '../lib/units.js'
  import { localName, profileOf, withSubclasses } from '@cimnemom/cim'
  import { readNames } from '../lib/view.js'
  import { keep } from '../lib/way.svelte.js'
  import Choose from '../parts/Choose.svelte'
  import Chosen from '../parts/Chosen.svelte'
  import Columns from '../parts/Columns.svelte'
  import Copy from '../parts/Copy.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import Pages from '../parts/Pages.svelte'
  import Profile from '../parts/Profile.svelte'
  import SearchField from '../parts/SearchField.svelte'
  import TypeTiles from '../parts/TypeTiles.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Table from '../parts/Table.svelte'
  import Term from '../parts/Term.svelte'
  import Values from '../parts/Values.svelte'
  let { selection, data, navigate, settings } = $props()
  const terms = useTerms()
  const canMove = $derived(mayMove(selection))
  const titleOf = (type) => terms.mode === 'cim' ? localName(type) : readable(type)
  /** The columns do not depend on the other settings. Thus only a new selection of columns reads the data again. */
  const own = $derived(JSON.stringify(settingOf(settings.list, COLUMNS).value[selection.type] ?? null))

  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  let entered = $state('')
  // A reload gives a new selection with the same content. The text of the user must stay.
  const searched = $derived(selection.search)
  $effect(() => { entered = searched })
  const filter = keep('filter', '')
  const isUsed = keep('isUsed', true)
  const hasAllDigits = keep('hasAllDigits', false)
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const profiles = (graphs) => graphs.map((graph) => `${profileOf(graph)}${graph.startsWith('cgmes:model:') ? '' : ` (${graph.split(':')[1]})`}`).join(', ')

  const load = $derived.by(() => {
    const [now, wanted, pageNow, chosen] = [data, selection, page, JSON.parse(own)]
    return async (signal) => {
      const shared = await readContext(now, wanted)
      const { report, classes, graphs, types } = shared
      const ask = (sparql) => query(now.base, shared.key, sparql, signal)
      const context = { ...shared, ask }
      const type = types.find((item) => item.type === wanted.type)
      if (!graphs.length) return { report, mode: 'empty' }
      if (wanted.search) {
        const iri = identifier(wanted.search)
        if (iri) {
          const found = await readNames(context, [iri])
          return { report, mode: 'search', objects: [...found.values()], isComplete: true }
        }
        const most = limits().maxFound
        const [rows, others] = await Promise.all([ask(searchQuery(wanted.search, graphs, classes, type ? membersOf(type).types : wanted.type, most)), ask(external.findQuery(wanted.search, graphs))])
        const result = readSearch(rows, classes, most)
        const found = external.readFound(others)
        const more = await readNames(context, [...found.keys()].filter((object) => !result.objects.some(({ iri }) => iri === object)))
        return { report, mode: 'search', found, types: wanted.type ? [] : findTypes(types, wanted.search), isComplete: result.isComplete && others.length < external.LIMIT,
          objects: [...[...more.values()].filter((object) => !wanted.type || (type ? membersOf(type).types : [wanted.type]).includes(object.type)), ...result.objects] }
      }
      if (wanted.type) {
        if (!type?.total) return { report, mode: 'type', type, canAdd: withSubclasses(classes, wanted.type).some((name) => edit.targetsFor(edit.changeable(withFirstData(report.models, now.entries, classes)), classes, name).length) }
        const members = membersOf(type)
        const [sort, isDown] = [wanted.sort.replace(/^-/, ''), wanted.sort.startsWith('-')]
        const [found, fieldRows] = await Promise.all([ask(objectsQuery(members, classes, pageNow, { sort, isDown, all: graphs })),
          query(now.base, new URLSearchParams(model.versionParameters(wanted.at)), edit.fieldsQuery([...new Set([type.type, ...members.types].flatMap((name) => edit.classesOf(classes, name)))]), signal)])
        const rows = found.filter((row) => row.object)
        const profileFields = edit.readFields(fieldRows)
        const fields = new Map([...profileFields.values()].flatMap((profile) => [...profile]))
        const all = [...fields.keys()].filter((property) => !/\.(name|description|mRID)$/.test(property)).sort((a, b) => localName(a).localeCompare(localName(b), 'en'))
        const columns = chosen ? all.filter((property) => chosen.includes(property)) : keyProperties(all)
        const objects = rows.slice(0, ROWS).map((row) => ({ iri: row.object.value, name: row.name?.value ?? '', description: row.description?.value ?? '', type: row.type.value }))
        const cellRows = objects.length && columns.length ? await ask(cellsQuery(objects.map(({ iri }) => iri), columns, graphs)) : []
        const cells = readCells(cellRows, members.graphs)
        const targets = [...new Set([...cells.values()].flat().filter((value) => value.type === 'uri' && /^urn:uuid:/i.test(value.value)).map(({ value }) => value))]
        const nameless = objects.filter((object) => !object.name).map(({ iri }) => iri)
        const names = await readNames(context, [...targets, ...nameless])
        await terms.load(columns)
        return { report, mode: 'type', type, members, fields, all, columns, sources: readSources(cellRows, members.graphs, profileFields), cells, names, objects: objects.map((object) => object.name ? object : { ...object, label: names.get(object.iri)?.label }) }
      }
      await terms.load(types.map((item) => item.type))
      return { report, mode: 'types', types, usual: usualTypes(types, classes) }
    }
  })
  const isShown = (item) => (!selection.profile || [...item.creators, ...item.describers].includes(selection.profile)) && (!isUsed.value || item.total) && (!item.isGeneral || filter.value.trim()) && `${item.name} ${readable(item.type)}`.toLowerCase().includes(filter.value.trim().toLowerCase())
  const scales = (result, property) => {
    const scale = columnScale(result.objects.flatMap((object) => (result.cells.get(`${object.iri} ${property}`) ?? []).map(({ value }) => value)), terms.get(property)?.unit)
    return hasAllDigits.value ? { ...scale, decimals: null } : scale
  }
  const changeSort = (name, isDown) => navigate({ sort: `${isDown ? '-' : ''}${name}`, page: '' })
  const search = (event) => {
    event.preventDefault()
    navigate({ search: entered.trim(), page: '' })
  }
</script>

<svelte:head><title>{selection.type ? titleOf(selection.type) : 'Data'} – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet partsOf(item)}{#if item.parts.length}<small class="quiet parts">{item.parts.slice(0, 3).map((part) => `${part.count.toLocaleString('en')} ${titleOf(part.type)}`).join(', ')}{item.parts.length > 3 ? ` and ${item.parts.length - 3} more` : ''}</small>{/if}{/snippet}
{#snippet typeTable(types, label)}
  <Table {label} columns={['Type', 'Profile', 'Objects', 'Description']}>
    {#each types as item (item.type)}
      <tr><th scope="row"><a href={link({ type: item.type, page: '' })}>{titleOf(item.type)}</a>{@render partsOf(item)}</th><td><Profile of={item.creators} /><Profile of={item.describers} isQuiet /></td><td class="number">{item.total.toLocaleString('en')}</td>
        <td class="text"><div class="short">{terms.get(item.type)?.comment ?? ''}</div></td></tr>
    {/each}
  </Table>
{/snippet}

{#snippet nameCell(object)}<th scope="row">{#if canMove}<Choose {object} />{/if}<ObjectLink {selection} {object} />{#if cut.isCut(object.iri, selection.dataset)}{' '}<span class="mark edited">{SELECT.mark}</span>{/if}</th>{/snippet}
{#snippet columnHeader({ property, title, scale, source })}<Term iri={property} name={title} unit={scale.text} profile={source} />{/snippet}

{#if selection.type || selection.search}<nav class="path" aria-label="Path"><ol><li><a href={link({ type: '', search: '', page: '', sort: '' })}>All types</a></li></ol></nav>{/if}
<div class="title-line"><h1>{selection.type ? titleOf(selection.type) : selection.search ? 'Search' : 'Data'}</h1>{#if selection.type}<Term iri={selection.type} isIcon />{/if}</div>
{#if !selection.type && !selection.search}<PageParts {selection} />{/if}
<form class="search" onsubmit={search}>
  <SearchField id="search" {selection} {data} {navigate} bind:value={entered} label="Search for a name or an identifier" placeholder={selection.type ? 'Name, for example T1*' : 'Name, type or identifier, for example T1*'} onclear={() => selection.search && navigate({ search: '', page: '' })} />
  <Button type="submit" size="field">Search</Button>
</form>

{#snippet actions(type, canAdd = false)}
  {#if !type?.isGeneral}<StartEdit {selection} {navigate} change={{ ...model.NO_DETAILS, view: 'edit', type: selection.type }}>New {selection.type ? titleOf(selection.type) : 'object'}</StartEdit>{/if}
  {#if type?.total || canAdd}<a href={link({ view: 'table', page: '' })}>{type?.total ? 'Show as a table' : 'Add many objects with a CSV file'}</a>{/if}
{/snippet}

<Loader {load} title="The objects did not load">
  {#snippet children(result)}
    <Gaps report={result.report} {selection} />
    {#if result.mode === 'empty'}
      <p>No data in this context. {#if selection.mas.length}<a href={link({ mas: [], page: '' })}>Select all authorities</a>{' '}or{' '}{/if}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'files' })}>import files</a></p>
      <AbsentAuthorities {selection} entries={data.entries} />
    {:else if result.mode === 'types'}
      {#if result.usual.length}<TypeTiles types={result.usual} {selection} />{/if}
      <div class="row">{@render actions()}</div>
      {const shown = $derived(result.types.filter(isShown))}
      <h2>Types <span class="quiet" role="status">{shown.length.toLocaleString('en')}{isUsed.value ? '' : `, ${shown.filter((item) => item.total).length} with objects`}</span></h2>
      <div class="filter"><Search size="sm" bind:value={filter.value} labelText="Filter the types" placeholder="Filter" />
        <Select size="sm" inline labelText="Profile" selected={selection.profile} on:update={(event) => event.detail !== selection.profile && navigate({ profile: event.detail })}><SelectItem value="" text="all" />{#each [...new Set(result.types.flatMap((item) => [...item.creators, ...item.describers]))].sort() as name (name)}<SelectItem value={name} text={name} />{/each}</Select>
        <Checkbox labelText="With objects" bind:checked={isUsed.value} /></div>
      {@render typeTable(shown.filter((item) => item.isCreated), 'Types')}
      {#if shown.some((item) => !item.isCreated)}
        <details open={Boolean(filter.value.trim())}><summary>Only described <span class="quiet">{shown.filter((item) => !item.isCreated).length}</span></summary>
          {@render typeTable(shown.filter((item) => !item.isCreated), 'Types that are only described')}</details>
      {/if}
    {:else if result.mode === 'search'}
      {#if result.types?.length}<h2>Types</h2><TypeTiles types={result.types} {selection} /><h2>Objects</h2>{/if}
      <p role="status">{!result.objects.length ? `No object found for "${selection.search}"${selection.mas.length ? ` in ${selection.mas.map(model.showAuthority).join(', ')}` : ''} at this scenario time.` : result.isComplete && result.objects.length <= 200 ? counted(result.objects.length, 'object') : `${Math.min(result.objects.length, 200)} of ${result.isComplete ? '' : 'more than '}${counted(result.objects.length, 'object')}`}{#if !result.objects.length && selection.mas.length}{' '}<a href={link({ mas: [], page: '' })}>Search in all authorities</a>{/if}</p>
      {#if !result.objects.length}<AbsentAuthorities {selection} entries={data.entries} />{/if}
      {#if result.objects.length}
        <Table label="Objects that were found" columns={['Name', ...result.found?.size ? ['Name in other systems'] : [], 'Type', 'Profile', 'Identifier']}>
          {#each result.objects.slice(0, 200) as object (object.iri)}
            <tr class={{ chosen: cut.chosen.has(object.iri) }}>{@render nameCell(object)}{#if result.found?.size}<td class="text">{(result.found.get(object.iri) ?? []).map((item) => `${item.system} ${item.name}`).join(', ')}</td>{/if}<td>{titleOf(object.type)}</td><td><Profile of={profileOf(object.graph)} /></td><td><Copy text={object.iri} /></td></tr>
          {/each}
        </Table>
        <Chosen {selection} {data} />
      {/if}
    {:else if !result.type?.total}
      <div class="row">{@render actions(result.type, result.canAdd)}</div>
      <p>No objects of this type in this context.</p>
      <AbsentAuthorities {selection} entries={data.entries} />
    {:else}

      {#if result.type.parts.length}<p>By type: {#each [...result.type.count ? [{ ...result.type, isSame: true }] : [], ...result.type.parts] as part, i (part.type)}{i ? ', ' : ''}{part.count.toLocaleString('en')} {#if part.isSame}{titleOf(part.type)} without a subtype{:else}<a href={link({ type: part.type, page: '', sort: '' })}>{titleOf(part.type)}</a>{/if}{/each}</p>{/if}
      {const hasTypes = $derived(result.members.types.length > 1)}
      {const names = $derived(namesOfProperties(result.all, terms.mode))}
      {const hasDescription = $derived(result.objects.some(({ name, description }) => description && description !== name))}
      <div class="row list-line"><span role="status" title={`From ${profiles(result.members.graphs)}`}>{counted(result.type.total, 'object')}</span>{@render actions(result.type)}
        {#if result.columns.some((property) => scales(result, property).decimals !== null || hasAllDigits.value)}<Checkbox labelText="All digits" bind:checked={hasAllDigits.value} />{/if}
        <Columns type={selection.type} all={result.all} shown={result.columns} {names} {settings} /></div>
      <Table label="Objects" sort={selection.sort.replace(/^-/, '')} isDown={selection.sort.startsWith('-')} onsort={changeSort}
        columns={[{ text: 'Name', sort: '' }, ...hasTypes ? ['Type'] : [], ...result.columns.map((property) => ({ header: columnHeader, property, source: result.sources.get(property), scale: scales(result, property), title: names.get(property),
          isNumber: isNumeric(result.fields.get(property).datatype), sort: result.fields.get(property).kind === 'value' ? property : undefined })), ...hasDescription ? [{ text: 'Description', sort: 'description' }] : [], 'Identifier']}>
        {#each result.objects as object (object.iri)}
          <tr class={{ chosen: cut.chosen.has(object.iri) }}>{@render nameCell(object)}{#if hasTypes}<td>{titleOf(object.type)}</td>{/if}
            {#each result.columns as property (property)}<td class={{ number: isNumeric(result.fields.get(property).datatype) }}><Values values={result.cells.get(`${object.iri} ${property}`) ?? []} {property} names={result.names} {selection} scale={scales(result, property)} /></td>{/each}
            {#if hasDescription}<td class="text">{object.description}</td>{/if}<td><Copy text={object.iri} /></td></tr>
        {/each}
      </Table>
      <Pages {page} size={ROWS} count={result.type.total} unit="object" link={(number) => link({ page: number || '' })} />
      <Chosen {selection} {data} />
    {/if}
  {/snippet}
</Loader>
