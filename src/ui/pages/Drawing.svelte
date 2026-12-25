<script>
  import * as model from '../lib/model.js'
  import * as picture from '../lib/picture.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import Picture from '../parts/Picture.svelte'
  let { selection, data, navigate } = $props()
  const isMap = $derived(selection.view === 'map')
  const load = $derived.by(() => {
    const [now, wanted, map] = [data, selection, isMap]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report, classes, graphs, ask } = context
      const many = async (name, sparql) => (await Promise.all(picture.sourcesOf(classes, graphs, name).map((source) => ask(sparql(source, wanted.object))))).flat()
      const states = picture.statesQuery(classes, graphs)
      const [itemRows, pointRows, stateRows, diagrams] = await Promise.all(map ? [many('Location', picture.locationsQuery), many('PositionPoint', picture.positionsQuery), []]
        : [many('Diagram', picture.diagramItemsQuery), many('Diagram', picture.diagramPointsQuery), states ? ask(states) : [], many('Diagram', picture.diagramsQuery)])
      if (pointRows.length > picture.MAX_POINTS) return { report, isTooLarge: true }
      const drawing = map ? picture.readMap(itemRows, pointRows) : picture.readDiagram(itemRows, pointRows)
      const found = await readNames(context, [...new Set(drawing.items.map((item) => item.object).filter(Boolean))])
      return { report, ...drawing, title: map ? 'Map' : diagrams.find((row) => row.diagram?.value === wanted.object)?.name?.value ?? 'Diagram',
        items: picture.describe(drawing.items, found, classes, picture.readStates(stateRows)) }
    }
  })
</script>

<svelte:head><title>{isMap ? 'Map' : 'Diagram'} – {selection.dataset} – cimnemom</title></svelte:head>
<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'diagrams' })}>All diagrams</a></p>
<Loader {load}>
  {#snippet children(result)}
    <h1>{result.title ?? (isMap ? 'Map' : 'Diagram')}</h1>
    <ContextForm entries={data.entries} {selection} {navigate} isShort />
    <Gaps report={result.report} {selection} />
    {#if result.isTooLarge}<p>This drawing has more than {picture.MAX_POINTS.toLocaleString('en')} points. Select fewer authorities.</p>
    {:else if !result.items.length}<p>This context contains no positions for this drawing.</p>
    {:else}
      <p role="status">{result.items.length.toLocaleString('en')} parts.{isMap && !result.hasDegrees ? ` The map has no longitude and latitude, because the program does not know the coordinate system ${result.system || 'without a name'}.` : ''}{result.hidden ? ` ${result.hidden} locations use a different coordinate system and are not visible.` : ''}{result.skipped ? ` ${result.skipped} points have no correct numbers.` : ''}</p>
      <Picture items={result.items} label={result.title} {selection} hasDegrees={isMap && result.hasDegrees} />
      <p class="quiet">{isMap ? 'The map has no background, because a request for one would tell a different server which area you look at.' : 'A full square is a closed switch, and an empty square is an open switch.'}</p>
    {/if}
  {/snippet}
</Loader>
