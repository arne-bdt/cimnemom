<script>
  import { Checkbox, InlineLoading, InlineNotification, Select, SelectItem } from 'carbon-components-svelte'
  import { hasBackground } from '../lib/background.js'
  import * as electric from '../lib/electric.js'
  import * as model from '../lib/model.js'
  import * as paint from '../lib/paint.js'
  import * as picture from '../lib/picture.js'
  import { symbolOf } from '../lib/symbols.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import Picture from '../parts/Picture.svelte'
  import Problem from '../parts/Problem.svelte'
  let { selection, data, navigate } = $props()
  const isMap = $derived(selection.view === 'map')
  const mode = $derived(paint.readMode(selection.mode))
  // A different mode needs a different picture of the same data. Thus these two parameters do not load the data again.
  const wanted = $derived(JSON.stringify({ ...selection, mode: '', flow: '' }))
  const load = $derived.by(() => {
    const [now, chosen, map] = [data, JSON.parse(wanted), isMap]
    return async (signal) => {
      const context = await openContext(now, chosen, signal)
      const { report, classes, graphs, ask } = context
      const many = async (name, sparql) => (await Promise.all(picture.sourcesOf(classes, graphs, name).map((source) => ask(sparql(source, chosen.object))))).flat()
      const [background, structureRows, itemRows, pointRows, diagrams] = await Promise.all([map && hasBackground(), ask(electric.structureQuery(classes, graphs)), ...map ? [many('Location', picture.locationsQuery), many('PositionPoint', picture.positionsQuery), []]
        : [many('Diagram', picture.diagramItemsQuery), many('Diagram', picture.diagramPointsQuery), many('Diagram', picture.diagramsQuery)]])
      if (pointRows.length > picture.MAX_POINTS) return { report, isTooLarge: true }
      const drawing = map ? picture.readMap(itemRows, pointRows) : picture.readDiagram(itemRows, pointRows)
      const structure = electric.readStructure(structureRows)
      const objects = [...new Set(drawing.items.map((item) => item.object).filter(Boolean))]
      const found = await readNames(context, [...new Set(objects.flatMap((object) => [object, structure.detailOf(object).unitId]).filter(Boolean))])
      return { report, ...drawing, background: background && drawing.hasDegrees, classes, structure, context, title: map ? 'Map' : diagrams.find((row) => row.diagram?.value === chosen.object)?.name?.value ?? 'Diagram',
        colors: paint.voltageColors(structure.voltages), items: picture.describe(drawing.items, found, classes, structure).map((item) => ({ ...item, isWire: structure.terminals.has(item.object) })) }
    }
  })

  /** The results of a power flow. Many diagrams do not need them, thus they load only for the modes that show them. */
  const RESULT_PROFILES = ['SvPowerFlow', 'SvVoltage']
  const loaded = new WeakMap()
  function resultsOf(result) {
    if (!loaded.has(result)) loaded.set(result, (async () => {
      const { context: { classes, graphs, ask, report } } = result
      const sources = new Set(RESULT_PROFILES.flatMap((name) => picture.sourcesOf(classes, graphs, name).flatMap((source) => source.graphs)))
      const outdated = report.models.filter((item) => sources.has(item.graph) && item.outdated)
      return { ...electric.readResults(await ask(electric.resultsQuery(classes, graphs)), result.structure), outdated }
    })())
    return loaded.get(result)
  }
  const SOURCES = new Set(['thermal', 'nuclear', 'hydro', 'wind', 'solar', 'battery', 'synchronous', 'source', 'network', 'equivalent', 'inverter', 'currentConverter', 'voltageConverter'])
  const supplies = new WeakMap()
  function supplyOf(result, found) {
    if (!supplies.has(result)) supplies.set(result, electric.readSupply(result.structure, (object) => SOURCES.has(symbolOf(result.classes, found.get(object)?.type ?? ''))))
    return supplies.get(result)
  }
  /** The types of all equipment, and not only of the equipment in this drawing. A source can be on a different diagram. */
  const typesOf = new WeakMap()
  const readTypes = (result) => typesOf.get(result) ?? typesOf.set(result, readNames(result.context, [...result.structure.equipment.keys()])).get(result)

  async function dress(result, mode, needsFlow) {
    const results = mode === 'loading' || mode === 'voltage' || needsFlow ? await resultsOf(result) : null
    const supply = mode === 'supply' ? supplyOf(result, await readTypes(result)) : null
    const items = paint.turnWindings(paint.paint(result.items, { mode, colors: result.colors, structure: result.structure, results, supply }), result.structure)
    let image = null
    if (mode === 'voltage') {
      const points = [...new Map(items.filter((item) => item.perUnit !== undefined && item.symbol !== 'line').map((item) => [item.points[0].join(), { x: item.points[0][0], y: item.points[0][1], value: item.perUnit }])).values()]
      if (points.length) {
        const raster = paint.heat(points, picture.boxOf(items, picture.sizeOf(items)))
        const canvas = Object.assign(document.createElement('canvas'), { width: raster.width, height: raster.height })
        canvas.getContext('2d').putImageData(new ImageData(raster.bytes, raster.width, raster.height), 0, 0)
        image = { href: canvas.toDataURL(), box: raster.box }
      }
    }
    return { items, results, image, arrows: needsFlow && results ? paint.arrows(items, result.structure) : [], top: paint.highest(items, mode) }
  }
  let chosenColors = $state.raw(new Set())
  $effect(() => { void mode; chosenColors = new Set() })
  const toggle = (tone) => { const next = new Set(chosenColors); if (!next.delete(tone)) next.add(tone); chosenColors = next }
  const legendOf = (result, items) => {
    if (mode === 'loading') return [...paint.LOADS.map(([, tone, text]) => [tone, text]), ['plain', 'no value or no limit']]
    if (mode === 'voltage') return [...paint.DEVIATIONS.map(([, tone, text]) => [tone, text]), ['plain', 'no value']]
    const used = new Set(items.flatMap((item) => item.voltages))
    const levels = [...result.colors].filter(([value]) => used.has(value)).map(([value, tone]) => [tone, paint.showVoltage(value)])
    return mode === 'supply' ? [...levels, ['dead', 'no supply']] : levels
  }
  /** Why a mode shows no values. */
  function noteOf(result, drawn) {
    const { results } = drawn
    if (!results) return ''
    const leftOut = result.report.leftOut.find((item) => /^cgmes:model:SV:/.test(item.data))
    if (!results.hasFlows && !results.hasVoltages) return leftOut ? `The results of the power flow (SV) are not in this context: ${leftOut.reason}` : 'This context contains no results of a power flow (profile SV). They can exist for a different scenario time.'
    if (mode === 'loading' && !results.hasLimits) return 'This context contains no permanent limits. Thus a loading is not available.'
    if (mode === 'loading' && !drawn.items.some((item) => item.loading)) return 'No object of this drawing has a power flow and a permanent limit.'
    return selection.flow && !drawn.arrows.length ? 'No line of this drawing has a power flow with a clear direction.' : ''
  }
  const TOP = { loading: 'Highest loading', voltage: 'Largest difference from the nominal voltage' }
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
      <div class="row">
        <Select size="sm" labelText="Colors" selected={mode} on:update={(event) => event.detail !== mode && navigate({ mode: event.detail })}>
          {#each Object.entries(paint.MODE_NAMES) as [value, text] (value)}<SelectItem {value} {text} />{/each}
        </Select>
        <Checkbox labelText="Direction of the power flow" checked={Boolean(selection.flow)} on:check={(event) => event.detail !== Boolean(selection.flow) && navigate({ flow: event.detail ? '1' : '' })} />
      </div>
      <p role="status">{result.items.length.toLocaleString('en')} parts.{isMap && !result.hasDegrees ? ` The map has no longitude and latitude, because the program does not know the coordinate system ${result.system || 'without a name'}.` : ''}{result.hidden ? ` ${result.hidden} locations use a different coordinate system and are not visible.` : ''}{result.skipped ? ` ${result.skipped} points have no correct numbers.` : ''}</p>
      {#await dress(result, mode, Boolean(selection.flow))}
        <InlineLoading description="Calculate the drawing …" />
      {:then drawn}
        {#if drawn.results?.outdated.length}<InlineNotification kind="warning" lowContrast hideCloseButton focusOnOpen={false} title="The results are not up to date." subtitle="A calculation made them for an older version of the grid. The flows and voltages can be incorrect." />{/if}
        {const note = $derived(noteOf(result, drawn))}
        {#if note}<p class="problem" role="status">{note}</p>{/if}
        <div class="colors" role="group" aria-label="Colors in this drawing">
          {#each legendOf(result, drawn.items) as [tone, text] (text)}<button type="button" class={tone} aria-pressed={chosenColors.has(tone)} onclick={() => toggle(tone)}><span class="swatch"></span>{text}</button>{/each}
        </div>
        <Picture items={drawn.items} arrows={drawn.arrows} image={drawn.image} wanted={chosenColors} top={drawn.top} topTitle={TOP[mode] ?? ''} label={result.title} {selection} hasDegrees={isMap && result.hasDegrees} hasBackground={result.background} />
      {:catch error}<Problem {error} />{/await}
      <p class="quiet">Select colors in the list to see only these parts.{isMap ? result.background || !result.hasDegrees ? '' : ' This service has no background for the map. An operator can add it.' : ' A full square is a closed breaker, and an empty square is an open breaker.'}</p>
    {/if}
  {/snippet}
</Loader>
