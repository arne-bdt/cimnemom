<script>
  import { Checkbox, InlineNotification, Select, SelectItem } from 'carbon-components-svelte'
  import { localName, sourcesOf } from '@cimnemom/cim'
  import * as diagrams from '@cimnemom/diagrams'
  import * as drawing from '@cimnemom/drawing'
  import Picture from '@cimnemom/drawing/Picture.svelte'
  import * as maps from '@cimnemom/map'
  import Background from '@cimnemom/map/Background.svelte'
  import Source from '@cimnemom/map/Source.svelte'
  import { may } from '../lib/access.js'
  import { drawSubstations, findDiagrams, substationsOf } from '../lib/drawings.js'
  import * as model from '../lib/model.js'
  import { readable } from '../lib/names.js'
  import { branchOf, isEdit } from '../lib/session.js'
  import { toggled } from '../lib/settings.js'
  import { keep } from '../lib/way.svelte.js'
  import { fileOf, openContext, readAvailable, readNames, reasonOf, resultModels } from '../lib/view.js'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import ObjectLink from '../parts/ObjectLink.svelte'
  import { useTerms } from '../lib/terms.svelte.js'
  let { selection, data, navigate } = $props()
  const terms = useTerms()
  const isMap = $derived(selection.view === 'map')
  const mode = $derived(drawing.readMode(selection.mode))
  const needsFlow = $derived(Boolean(selection.flow))
  // A different mode needs a different picture of the same data. The selected object only has a mark. Thus these parameters do not load the data again.
  const wanted = $derived(JSON.stringify({ ...selection, mode: '', flow: '', chosen: '' }))
  const load = $derived.by(() => {
    const [now, chosen, map] = [data, JSON.parse(wanted), isMap]
    return async (signal) => {
      const context = await openContext(now, chosen, signal)
      const { report, classes, graphs, ask } = context
      // Without a diagram in the address, the page finds one that shows the object.
      const diagramList = map || chosen.object ? [] : await findDiagrams(context, chosen.with)
      const diagram = chosen.object || diagramList[0]?.id
      if (!map && !diagram) return drawFromData(context, chosen.with)
      const many = async (name, sparql) => (await Promise.all(sourcesOf(classes, graphs, name).map((source) => ask(sparql(source, diagram))))).flat()
      const [background, functions, structureRows, itemRows, pointRows, titles] = await Promise.all([map && maps.hasBackground(), readAvailable(context, { drawing: drawing.contract }), ask(drawing.structureQuery(classes, graphs)), ...map ? [many('Location', maps.locationsQuery), many('PositionPoint', maps.positionsQuery), []]
        : [many('Diagram', diagrams.diagramItemsQuery), many('Diagram', diagrams.diagramPointsQuery), many('Diagram', diagrams.diagramsQuery)]])
      if (pointRows.length > drawing.MAX_POINTS) return { report, isTooLarge: true }
      const content = map ? maps.readMap(itemRows, pointRows) : diagrams.readDiagram(itemRows, pointRows)
      const structure = drawing.readStructure(structureRows)
      const objects = [...new Set(content.items.map((item) => item.object).filter(Boolean))]
      const found = await readNames(context, [...new Set(objects.flatMap((object) => [object, structure.detailOf(object).unitId]).filter(Boolean))])
      return { report, others: diagramList.slice(1), functions: functions.drawing, ...content, background: background && content.hasDegrees, classes, structure, context, title: map ? 'Map' : titles.find((row) => row.diagram?.value === diagram)?.name?.value ?? 'Diagram',
        ...dressed(content.items, found, classes, structure) }
    }
  })
  const dressed = (items, found, classes, structure) => ({ colors: drawing.voltageColors(structure.voltages), items: drawing.describe(items, found, classes, structure).map((item) => ({ ...item, isWire: structure.terminals.has(item.object) })) })
  /** No diagram of the data shows the object. Then the page draws its substation. */
  async function drawFromData(context, object) {
    const { report, classes, graphs, ask } = context
    const [functions, rows] = await Promise.all([readAvailable(context, { drawing: drawing.contract }), ask(drawing.structureQuery(classes, graphs))])
    const structure = drawing.readStructure(rows)
    const substations = object ? substationsOf(structure, object) : null
    const drawn = substations?.length === 0 || !structure.substations.length ? null : await drawSubstations(context, structure, substations)
    if (!drawn) return { report, items: [], isAbsent: true }
    const found = await readNames(context, [...new Set(drawn.items.flatMap((item) => [item.object, structure.detailOf(item.object).unitId]).filter(Boolean))])
    return { report, functions: functions.drawing, structure, classes, context, title: drawn.title, madeOf: substations ?? [], isTemporary: true, ...dressed(drawn.items, found, classes, structure) }
  }

  /** The results of a power flow. Many diagrams do not need them, thus they load only for the modes that show them. */
  const loaded = new WeakMap()
  function resultsOf(result) {
    if (!loaded.has(result)) loaded.set(result, (async () => {
      const { context } = result
      const { classes, graphs, ask, askFiles, report } = context
      const models = resultModels(context)
      // Two results can contain the same terminal. Only the view of the files tells them apart.
      const rows = models.length > 1 ? askFiles(drawing.resultsQuery(classes, report.models.map(fileOf))) : ask(drawing.resultsQuery(classes, graphs))
      return { ...drawing.readResults(await rows, result.structure, models.map(fileOf)), outdated: models.filter((item) => item.outdated) }
    })())
    return loaded.get(result)
  }
  const supplies = new WeakMap()
  function supplyOf(result, found) {
    if (!supplies.has(result)) supplies.set(result, drawing.readSupply(result.structure, (object) => drawing.isSource(drawing.symbolOf(result.classes, found.get(object)?.type ?? ''))))
    return supplies.get(result)
  }
  /** The types of all equipment, and not only of the equipment in this drawing. A source can be on a different diagram. */
  const typesOf = new WeakMap()
  const readTypes = (result) => typesOf.get(result) ?? typesOf.set(result, readNames(result.context, [...result.structure.equipment.keys()])).get(result)

  async function dress(result, mode, needsFlow) {
    const results = mode === 'loading' || mode === 'voltage' || needsFlow ? await resultsOf(result) : null
    const supply = mode === 'supply' ? supplyOf(result, await readTypes(result)) : null
    const items = drawing.turnWindings(drawing.paint(result.items, { mode, needsFlow, colors: result.colors, structure: result.structure, results, supply }), result.structure)
    let image = null
    if (mode === 'voltage') {
      const points = [...new Map(items.filter((item) => item.perUnit !== undefined && item.symbol !== 'line').map((item) => [item.points[0].join(), { x: item.points[0][0], y: item.points[0][1], value: item.perUnit }])).values()]
      if (points.length) {
        const raster = drawing.heat(points, drawing.boxOf(items, drawing.sizeOf(items)))
        const canvas = Object.assign(document.createElement('canvas'), { width: raster.width, height: raster.height })
        canvas.getContext('2d').putImageData(new ImageData(raster.bytes, raster.width, raster.height), 0, 0)
        image = { href: canvas.toDataURL(), box: raster.box }
      }
    }
    return { items, results, image, arrows: needsFlow && results ? drawing.arrows(items, result.structure) : [], top: drawing.highest(items, mode) }
  }
  const colors = $derived(keep(`colors ${mode}`, []))
  const chosenColors = $derived(new Set(colors.value))
  const toggle = (tone) => { colors.value = toggled(colors.value, tone, !chosenColors.has(tone)) }
  /** The visible area belongs to one selection of the data. */
  const area = $derived(keep(`area ${JSON.stringify([selection.mas, selection.with])}`, undefined))
  const legendOf = (result, items) => {
    if (mode === 'loading') return [...drawing.LOADS.map(([, tone, text]) => [tone, text]), ['plain', 'no value or no limit']]
    if (mode === 'voltage') return [...drawing.DEVIATIONS.map(([, tone, text]) => [tone, text]), ['plain', 'no value']]
    const used = new Set(items.flatMap((item) => item.voltages))
    const levels = [...result.colors].filter(([value]) => used.has(value)).map(([value, tone]) => [tone, drawing.showVoltage(value)])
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
<Loader {load} title={isMap ? 'The map did not load' : 'The diagram did not load'}>
  {#snippet children(result)}
    <h1>{result.title ?? (isMap ? 'Map' : 'Diagram')}</h1>
    <Gaps report={result.report} {selection} />
    {#if result.others?.length}<p>{selection.with ? 'The object is also on' : 'Other diagrams:'} {#each result.others as other, i (other.id)}{i ? ', ' : ''}<a href={model.writeSelection({ ...selection, object: other.id })}>{other.name}</a>{/each}.</p>{/if}
    {#if result.isTemporary}<p>Temporary drawing, only for you. No diagram in the data shows {selection.with ? 'this object' : 'the grid'}.
      {#if may('EDIT') && (isEdit(selection) || branchOf(selection))}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'draw', with: result.madeOf[0] ?? '' })}>New diagram</a>{/if}</p>{/if}
    {#if result.isAbsent}<p role="status">No diagram shows this object, and the data does not tell its substation. {#if selection.with}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'object', object: selection.with })}>Show the object</a>{/if}</p>
    {:else if result.isTooLarge}<p>This drawing has more than {drawing.MAX_POINTS.toLocaleString('en')} points. Select fewer authorities.</p>
    {:else if !result.items.length}<p>No positions for this drawing in this context. {#if may('EDIT')}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'files' })}>Import files</a>{/if}</p>
    {:else}
      <div class="row">
        <Select size="sm" labelText="Colors" selected={mode} on:update={(event) => event.detail !== mode && navigate({ mode: event.detail })}>
          {#each Object.entries(drawing.MODE_NAMES) as [value, text] (value)}<SelectItem {value} {text} disabled={value !== mode && !result.functions[value || 'structure'].isAvailable} />{/each}
        </Select>
        <Checkbox labelText="Flow direction" disabled={!selection.flow && !result.functions.flow.isAvailable} checked={Boolean(selection.flow)} on:check={(event) => event.detail !== Boolean(selection.flow) && navigate({ flow: event.detail ? '1' : '' })} />
      </div>
      {const absent = $derived(Object.entries(result.functions).filter(([name, item]) => !item.isAvailable && name !== mode && name !== 'state'))}
      {#if absent.length}<details class="quiet"><summary>Not available with this data: {absent.map(([, item]) => item.title).join(', ')}</summary>
        <ul>{#each absent as [name, item] (name)}<li>{item.title}: {reasonOf(item, result.report)}</li>{/each}</ul></details>{/if}
      {const remarks = $derived([isMap && !result.hasDegrees && `The map has no longitude and latitude, because the program does not know the coordinate system ${result.system || 'without a name'}.`, result.hidden && `${result.hidden} locations use a different coordinate system and are not visible.`, result.skipped && `${result.skipped} points have no correct numbers.`].filter(Boolean))}
      {#if remarks.length}<p role="status">{remarks.join(' ')}</p>{/if}
      <!-- The old picture stays until the new one is ready. Thus a reload does not change the visible area. -->
      {const calculate = $derived(((mode, needsFlow) => () => dress(result, mode, needsFlow))(mode, needsFlow))}
      {#key JSON.stringify([selection.mas, selection.with, result.title])}<Loader load={calculate} title="The values for the drawing did not load">{#snippet children(drawn)}
        {#if drawn.results?.outdated.length}<InlineNotification kind="warning" lowContrast hideCloseButton focusOnOpen={false} title="The results are not up to date." subtitle="A calculation made them for an older version of the grid. The flows and voltages can be incorrect." />{/if}
        {const note = $derived(noteOf(result, drawn))}
        {#if note}<p class="problem" role="status">{note}</p>{/if}
        <div class="colors" role="group" aria-label="Colors in this drawing" title="Select colors to see only these parts">
          {#each legendOf(result, drawn.items) as [tone, text] (text)}<button type="button" class={tone} aria-pressed={chosenColors.has(tone)} onclick={() => toggle(tone)}><span class="swatch"></span>{text}</button>{/each}
          {#if !isMap}<span class="quiet">■ closed breaker, □ open breaker</span>{/if}
        </div>
        <Picture items={drawn.items} arrows={drawn.arrows} image={drawn.image} wanted={chosenColors} top={drawn.top} topTitle={TOP[mode] ?? ''} label={result.title} start={selection.chosen || selection.with} area={area.value} onarea={(value) => { area.value = value }} onselect={(object) => navigate({ chosen: object }, true)} linesOf={isMap && result.hasDegrees ? maps.degreeLines : null} background={result.background ? background : null} source={result.background ? source : null} typeName={terms.mode === 'cim' ? localName : readable}>
          {#snippet link(iri)}<ObjectLink {selection} object={{ iri, name: 'Show the object' }} />{/snippet}
        </Picture>
      {/snippet}</Loader>{/key}
      {#if isMap && result.hasDegrees && !result.background}<p class="quiet">This service has no background for the map. An operator can add it.</p>{/if}
    {/if}
  {/snippet}
</Loader>

{#snippet background({ seen, unit, onready })}<Background {seen} {unit} {onready} />{/snippet}
{#snippet source()}<Source />{/snippet}
