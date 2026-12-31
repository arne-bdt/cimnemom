<script>
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { sourcesOf } from '@cimnemom/cim'
  import { contract as diagramContract, diagramsQuery } from '@cimnemom/diagrams'
  import { contract as mapContract, locationsQuery } from '@cimnemom/map'
  import { openContext, readAvailable, reasonOf } from '../lib/view.js'
  import { branchOf, isEdit } from '../lib/session.js'
  import Gaps from '../parts/Gaps.svelte'
  import AbsentAuthorities from '../parts/AbsentAuthorities.svelte'
  import Loader from '../parts/Loader.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data } = $props()
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, ...change })
  const load = $derived.by(() => {
    const [now, wanted] = [data, selection]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report, classes, graphs, ask } = context
      const many = async (name, sparql) => (await Promise.all(sourcesOf(classes, graphs, name).map((source) => ask(sparql(source))))).flat()
      const [functions, diagrams, locations] = await Promise.all([readAvailable(context, { diagrams: diagramContract, map: mapContract }), many('Diagram', diagramsQuery), many('Location', locationsQuery)])
      return { report, functions, locations: new Set(locations.map((row) => row.object.value)).size,
        diagrams: diagrams.filter((row) => row.diagram).map((row) => ({ id: row.diagram.value, name: row.name?.value || row.diagram.value, count: Number(row.count.value) })).sort((a, b) => a.name.localeCompare(b.name, 'en', { numeric: true })) }
    }
  })
</script>

<svelte:head><title>Diagrams – {selection.dataset} – cimnemom</title></svelte:head>
<h1>Diagrams and map</h1>
<Loader {load} title="The list of the diagrams did not load">
  {#snippet children(result)}
    <Gaps report={result.report} {selection} />
    {#if result.locations}<p><a href={link({ view: 'map' })}>Show the map</a> with {counted(result.locations, 'object')}.</p>{:else}<p>There is no map. {reasonOf(result.functions.map.show, result.report)}</p>{/if}
    {#if may('EDIT') && (isEdit(selection) || branchOf(selection))}
      {#if result.functions.diagrams.make.isAvailable}<p><a href={link({ view: 'draw' })}>Make a diagram</a> from the data of the grid.</p>
      {:else}<p>You cannot make a diagram. {reasonOf(result.functions.diagrams.make, result.report)}</p>{/if}
    {/if}
    {#if result.diagrams.length}
      <Table label="Diagrams" columns={['Diagram', 'Parts']}>
        {#each result.diagrams as diagram (diagram.id)}<tr><th scope="row"><a href={link({ view: 'diagram', object: diagram.id })}>{diagram.name}</a></th><td class="number">{diagram.count.toLocaleString('en')}</td></tr>{/each}
      </Table>
    {:else}<p>There are no diagrams. {reasonOf(result.functions.diagrams.show, result.report)}</p>{/if}
    {#if !result.locations || !result.diagrams.length}<AbsentAuthorities {selection} entries={data.entries} />{/if}
  {/snippet}
</Loader>
