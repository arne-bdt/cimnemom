<script>
  import { Button, Search } from 'carbon-components-svelte'
  import * as model from '../lib/model.js'
  import { ROWS, commentsQuery, identifier, objectsQuery, readComment, readSearch, readTypes, searchQuery, typesQuery } from '../lib/objects.js'
  import { localName, profileOf } from '@cimnemom/cim'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import StartEdit from '../parts/StartEdit.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate } = $props()

  const page = $derived(Math.max(0, Number.parseInt(selection.page, 10) || 0))
  let entered = $state('')
  // A reload gives a new selection with the same content. The text of the user must stay.
  const searched = $derived(selection.search)
  $effect(() => { entered = searched })
  let filter = $state('')
  const link = (change) => model.writeSelection({ ...selection, ...change })
  const profiles = (graphs) => graphs.map((graph) => `${profileOf(graph)}${graph.startsWith('cgmes:model:') ? '' : ` (${graph.split(':')[1]})`}`).join(', ')

  const load = $derived.by(() => {
    const [now, wanted, pageNow] = [data, selection, page]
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
        return { report, mode: 'search', ...readSearch(await ask(searchQuery(wanted.search, graphs, classes, wanted.type)), classes) }
      }
      const types = readTypes(await ask(typesQuery(graphs)), classes)
      if (wanted.type) {
        const type = types.find((item) => item.type === wanted.type)
        const rows = type ? await ask(objectsQuery(type, classes, pageNow)) : []
        return { report, mode: 'type', type, hasMore: rows.length > ROWS,
          objects: rows.slice(0, ROWS).map((row) => ({ iri: row.object.value, name: row.name?.value ?? '', description: row.description?.value ?? '' })) }
      }
      const comments = new Map((types.length ? await ask(commentsQuery(types.map((item) => item.type))) : []).filter((row) => row.item).map((row) => [row.item.value, readComment(row.comment?.value)]))
      return { report, mode: 'types', types: types.map((item) => ({ ...item, comment: comments.get(item.type) ?? '' })) }
    }
  })
  const matches = (item) => item.name.toLowerCase().includes(filter.trim().toLowerCase())
  const search = (event) => {
    event.preventDefault()
    navigate({ search: entered.trim(), page: '' })
  }
</script>

<svelte:head><title>{selection.type ? localName(selection.type) : 'Objects'} – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet typeTable(types, label)}
  <Table {label} columns={['Type', 'Profile', 'Objects', 'Description']}>
    {#each types as item (item.type)}
      <tr><th scope="row"><a href={link({ type: item.type, page: '' })} title={item.type}>{item.name}</a></th><td>{profiles(item.graphs)}</td><td class="number">{item.count.toLocaleString('en')}</td>
        <td class="text"><div class="short" title={item.comment}>{item.comment}</div></td></tr>
    {/each}
  </Table>
{/snippet}

<h1>{selection.type ? localName(selection.type) : 'Objects'}</h1>
{#if selection.type || selection.search}<p><a href={link({ type: '', search: '', page: '' })}>All types</a></p>{/if}
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<form class="search" onsubmit={search}>
  <Search bind:value={entered} labelText="Search for a name or an identifier" placeholder={selection.type ? `Name of a ${localName(selection.type)}, for example T1*` : 'Name or identifier, for example T1*'} on:clear={() => selection.search && navigate({ search: '', page: '' })} />
  <Button type="submit" size="field">Search</Button>
</form>

<p><StartEdit {selection} {navigate} change={{ ...model.NO_DETAILS, view: 'edit', type: selection.type }}>New {selection.type ? localName(selection.type) : 'object'}</StartEdit>
  {#if selection.type}<a href={link({ view: 'table', page: '' })}>Show as a table</a>{/if}</p>

<Loader {load}>
  {#snippet children(result)}
    <Gaps report={result.report} {selection} />
    {#if result.mode === 'empty'}
      <p>This context contains no data.</p>
    {:else if result.mode === 'types'}
      <div class="filter"><Search size="sm" bind:value={filter} labelText="Filter the types" placeholder="Filter the types" /></div>
      {@render typeTable(result.types.filter((item) => item.isCreated && matches(item)), 'Types')}
      {#if result.types.some((item) => !item.isCreated)}
        <h2>Only described in this context</h2>
        <p>The profiles of this data give more values to these objects, but they do not create objects of these types.</p>
        {@render typeTable(result.types.filter((item) => !item.isCreated && matches(item)), 'Types that are only described')}
      {/if}
    {:else if result.mode === 'search'}
      <p role="status">{result.objects.length === 0 ? 'No object was found.' : `${Math.min(result.objects.length, 200)} of ${result.isComplete ? '' : 'more than '}${result.objects.length} objects.`}</p>
      {#if result.objects.length}
        <Table label="Objects that were found" columns={['Name', 'Type', 'Profile', 'Identifier']}>
          {#each result.objects.slice(0, 200) as object (object.iri)}
            <tr><th scope="row"><ObjectLink {selection} {object} /></th><td>{localName(object.type)}</td><td>{profiles([object.graph])}</td><td><code>{object.iri}</code></td></tr>
          {/each}
        </Table>
      {/if}
    {:else if !result.type}
      <p>This context contains no objects of this type.</p>
    {:else}
      <p role="status">{result.type.count.toLocaleString('en')} objects from {profiles(result.type.graphs)}. This is page {page + 1} of {Math.max(1, Math.ceil(result.type.count / ROWS))}.</p>
      <Table label="Objects" columns={['Name', 'Description', 'Identifier']}>
        {#each result.objects as object (object.iri)}
          <tr><th scope="row"><ObjectLink {selection} {object} /></th><td class="text">{object.description}</td><td><code>{object.iri}</code></td></tr>
        {/each}
      </Table>
      <nav class="pages" aria-label="Pages of the table">
        {#if page > 0}<a href={link({ page: page > 1 ? page - 1 : '' })}>Previous page</a>{/if}
        {#if result.hasMore}<a href={link({ page: page + 1 })}>Next page</a>{/if}
      </nav>
    {/if}
  {/snippet}
</Loader>
