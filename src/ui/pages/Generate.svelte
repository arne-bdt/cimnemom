<script>
  import { may } from '../lib/access.js'
  import { Button, Checkbox, InlineLoading, RadioButton, RadioButtonGroup, Search, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { sendChanges } from '../lib/changes.js'
  import { query } from '../lib/api.js'
  import * as electric from '../lib/electric.js'
  import * as generate from '../lib/generate.js'
  import { compareNames, drawGrid } from '../lib/layout.js'
  import * as model from '../lib/model.js'
  import { MAX_POINTS, sourcesOf } from '../lib/picture.js'
  import { branchOf, isEdit, readAuthor, startEdit } from '../lib/session.js'
  import { symbolFor } from '../lib/symbols.js'
  import { openContext, readNames } from '../lib/view.js'
  import ContextForm from '../parts/ContextForm.svelte'
  import Gaps from '../parts/Gaps.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  let { selection, data, navigate } = $props()

  const load = $derived.by(() => {
    const [now, wanted] = [data, selection]
    return async (signal) => {
      const context = await openContext(now, wanted, signal)
      const { report, classes, graphs, ask } = context
      const target = generate.diagramProfile(classes)
      if (!target || !graphs.length) return { report, target }
      const structure = electric.readStructure(await ask(electric.structureQuery(classes, graphs)))
      const names = await readNames(context, structure.substations)
      // The first substation comes from the page of an object.
      const substations = structure.substations.map((id) => ({ id, name: names.get(id)?.name || id })).sort((a, b) => compareNames(a.name, b.name) || (a.id < b.id ? -1 : 1))
      const grids = generate.gridsOf(report.models, classes)
      const owners = grids.length > 1 ? await query(now.base, new URLSearchParams(model.versionParameters(wanted.at)), generate.ownersQuery(classes, grids), signal) : []
      return { report, target, context, structure, substations, grids, owners: new Map(owners.map((row) => [row.s.value, row.data.value])) }
    }
  })

  let scope = $state((() => selection.with ? 'selected' : 'all')())
  let isDetailed = $state((() => Boolean(selection.with))())
  let chosen = $state.raw(new Set((() => selection.with ? [selection.with] : [])()))
  let search = $state('')
  let name = $state('')
  let owner = $state('')
  let task = $state('')
  let problem = $state.raw(null)
  const toggle = (id, isChosen) => { const next = new Set(chosen); if (isChosen) next.add(id); else next.delete(id); chosen = next }
  const matches = (list) => { const text = search.trim().toLowerCase(); return list.filter((item) => chosen.has(item.id) || !text || item.name.toLowerCase().includes(text)) }
  const SHOWN = 60
  /** The selected owner, or the owner of the most substations. */
  const ownerOf = (result) => owner || generate.mainOwner(result.owners, scope === 'all' ? result.structure.substations : chosen) || result.grids[0].data
  const proposal = (result) => scope === 'all' ? isDetailed ? 'Grid with equipment' : 'Grid' : result.substations.filter((item) => chosen.has(item.id)).slice(0, 3).map((item) => item.name).join(', ') + (chosen.size > 3 ? ' and others' : '')

  async function make(result) {
    problem = null
    try {
      task = 'Calculate the diagram …'
      const { context, structure, target: { namespace, profile } } = result
      const { classes, graphs, ask, report } = context
      const ids = [...new Set([...structure.equipment.keys(), ...structure.levels, ...structure.substations, ...structure.nodes, ...[...structure.equipment.keys()].map((id) => structure.detailOf(id).unitId).filter(Boolean)])]
      const found = await readNames(context, ids)
      const infoOf = (id) => {
        const [object, detail] = [found.get(id), structure.detailOf(id)]
        return { name: object?.name ?? '', symbol: object?.type ? symbolFor(classes, object.type, { ...detail, unit: found.get(detail.unitId)?.type }) : 'dot' }
      }
      const places = (await Promise.all(sourcesOf(classes, graphs, 'Location').map((source) => ask(generate.substationPositionsQuery(source))))).flat()
      const substations = scope === 'all' ? null : [...chosen]
      const items = drawGrid(structure, infoOf, { substations, isDetailed, positions: generate.readPositions(places, new Set(structure.substations)) })
      const points = items.reduce((sum, item) => sum + item.points.length, 0)
      if (points > MAX_POINTS) throw new Error(`The diagram would have ${points.toLocaleString('en')} points. The limit is ${MAX_POINTS.toLocaleString('en')}. Select fewer substations, or do not draw the equipment.`)

      const grid = result.grids.find((item) => item.data === ownerOf(result))
      const { graph, isNew } = generate.targetOf(report.models, grid, profile)
      const id = generate.diagramIdentifier({ graph, substations, isDetailed })
      const statements = generate.diagramStatements(items, { id, namespace, name: name.trim() || proposal(result), nameOf: (object) => found.get(object)?.name })
      task = 'Send the diagram …'
      const edit = isEdit(selection) ? { branch: selection.at.slice('branch='.length), into: selection.into } : await startEdit(selection.dataset, branchOf(selection))
      const version = new URLSearchParams({ branch: edit.branch })
      const old = generate.readStatements(await query(data.base, version, generate.diagramQuery({ namespace, graph, id })))
      const changes = generate.differences(graph, old, statements)
      if (isNew && !(await query(data.base, version, generate.informationQuery(graph.replace(/^(cgmes:\w+):/, '$1-info:')))).length) {
        const [information, profiles] = await Promise.all([query(data.base, version, generate.informationQuery(grid.data.replace(/^(cgmes:\w+):/, '$1-info:'))), query(data.base, version, generate.profileQuery(profile))])
        if (!profiles.length) throw new Error(`The schema of the profile ${profile} does not contain the identifier of the profile.`)
        changes.unshift(...generate.informationStatements(information, { grid: grid.data, graph, profile, profileIri: profiles[0].profile.value }))
      }
      for (const part of generate.inParts(changes)) await sendChanges(data.base, edit.branch, part, { author: readAuthor(), message: 'Make a diagram' })
      navigate({ ...model.NO_DETAILS, view: 'diagram', object: id, at: `branch=${edit.branch}`, into: edit.into })
    } catch (error) {
      problem = error
    }
    task = ''
  }
</script>

<svelte:head><title>Make a diagram – {selection.dataset} – cimnemom</title></svelte:head>
<p><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'diagrams' })}>All diagrams</a></p>
<h1>Make a diagram</h1>
<ContextForm entries={data.entries} {selection} {navigate} isShort />
<Loader {load}>
  {#snippet children(result)}
    <Gaps report={result.report} {selection} />
    {#if !may('EDIT')}<p role="status">Your role does not permit this.</p>
    {:else if !isEdit(selection) && !branchOf(selection)}<p>You see an old version. Select a branch to make a diagram.</p>
    {:else if !result.target}<p>This dataset contains no schema with the class Diagram. Import the schema of the profile DL first.</p>
    {:else if !result.substations?.length || !result.grids.length}<p>This context contains no substations.</p>
    {:else}
      <p>The program calculates the diagram from the data. The same data always gives the same diagram. You see the result before you save it.</p>
      <form class="stack" onsubmit={(event) => { event.preventDefault(); make(result) }}>
        <RadioButtonGroup legendText="Content" bind:selected={scope}>
          <RadioButton value="all" labelText={`All ${result.substations.length.toLocaleString('en')} substations`} />
          <RadioButton value="selected" labelText="Selected substations" />
        </RadioButtonGroup>
        {#if scope === 'selected'}
          <fieldset><legend class="bx--label">Substations ({chosen.size} selected)</legend>
            <Search size="sm" bind:value={search} labelText="Find a substation" placeholder="Find a substation" />
            <div class="choices">{#each matches(result.substations).slice(0, SHOWN) as item (item.id)}<Checkbox labelText={item.name} checked={chosen.has(item.id)} on:check={(event) => event.detail !== chosen.has(item.id) && toggle(item.id, event.detail)} />{/each}</div>
            {#if matches(result.substations).length > SHOWN}<p class="quiet">The list shows the first {SHOWN} substations. Use the search to find others.</p>{/if}
          </fieldset>
        {/if}
        <Checkbox labelText="Draw the equipment of each substation" bind:checked={isDetailed} />
        {#if result.grids.length > 1}<Select size="sm" labelText="Authority that owns the diagram" selected={ownerOf(result)} on:update={(event) => { if (event.detail !== ownerOf(result)) owner = event.detail }}>
          {#each result.grids as grid (grid.data)}<SelectItem value={grid.data} text={model.showAuthority(grid.mas)} />{/each}</Select>{/if}
        <TextInput size="sm" labelText="Name" placeholder={proposal(result)} bind:value={name} />
        <div class="row"><Button size="small" type="submit" disabled={Boolean(task) || (scope === 'selected' && !chosen.size)}>Make the diagram</Button>
          {#if task}<InlineLoading description={task} />{/if}</div>
        {#if problem}<Problem error={problem} />{/if}
      </form>
    {/if}
  {/snippet}
</Loader>
