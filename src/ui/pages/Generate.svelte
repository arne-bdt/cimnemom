<script>
  import { may } from '../lib/access.js'
  import { Button, Checkbox, InlineLoading, RadioButton, RadioButtonGroup, Search, TextInput } from 'carbon-components-svelte'
  import { sendChanges } from '../lib/changes.js'
  import { query } from '../lib/api.js'
  import { explain, sourcesOf } from '@cimnemom/cim'
  import * as diagrams from '@cimnemom/diagrams'
  import { MAX_POINTS, readStructure, structureQuery, symbolFor } from '@cimnemom/drawing'
  import { objectPositionsQuery, readPositions } from '@cimnemom/map'
  import * as model from '../lib/model.js'
  import { branchOf, isEdit, readAuthor, startEdit } from '../lib/session.js'
  import * as targets from '../lib/target.js'
  import { openContext, readAvailable, readNames } from '../lib/view.js'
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
      const target = diagrams.diagramProfile(classes)
      const { make } = (await readAvailable(context, { diagrams: diagrams.contract })).diagrams
      if (!target || !make.isAvailable) return { report, target, make }
      const structure = readStructure(await ask(structureQuery(classes, graphs)))
      const names = await readNames(context, structure.substations)
      // The first substation comes from the page of an object.
      const substations = structure.substations.map((id) => ({ id, name: names.get(id)?.name || id })).sort((a, b) => diagrams.compareNames(a.name, b.name) || (a.id < b.id ? -1 : 1))
      const grids = targets.gridsOf(report.models, classes)
      const owners = grids.length > 1 ? await query(now.base, new URLSearchParams(model.versionParameters(wanted.at)), targets.ownersQuery(classes, grids), signal) : []
      return { report, target, make, context, structure, substations, grids, owners: new Map(owners.map((row) => [row.s.value, row.data.value])) }
    }
  })

  let scope = $state((() => selection.with ? 'selected' : 'all')())
  let isDetailed = $state((() => Boolean(selection.with))())
  let chosen = $state.raw(new Set((() => selection.with ? [selection.with] : [])()))
  let search = $state('')
  let name = $state('')
  let authority = $state(null)
  let task = $state('')
  let problem = $state.raw(null)
  const toggle = (id, isChosen) => { const next = new Set(chosen); if (isChosen) next.add(id); else next.delete(id); chosen = next }
  const matches = (list) => { const text = search.trim().toLowerCase(); return list.filter((item) => chosen.has(item.id) || !text || item.name.toLowerCase().includes(text)) }
  const SHOWN = 60
  /** The authorities of the drawn substations decide the owner of the diagram. */
  function ownerOf(result) {
    const sources = targets.sourcesOfDiagram(result.owners, result.grids, scope === 'all' ? result.structure.substations : chosen)
    // Only the common data of this context is a proposal. The list also contains the other authorities of the dataset.
    const proposals = targets.commonAuthorities(result.report.models, result.target.profile)
    const known = [...new Set([...proposals, ...targets.commonAuthorities(data.entries.map((entry) => entry.data), result.target.profile)])]
    const shared = authority ?? proposals[0] ?? ''
    const isShared = sources.authorities.length > 1
    // The dataset can contain shared diagrams of other grids for the same authority. All of them are one model.
    const other = isShared && data.entries.find((entry) => entry.data.data === targets.sharedTargetOf(shared, sources.grids, result.target.profile).graph)
    const more = other ? other.data.uses.map((use) => use.data).filter((graph) => !sources.grids.some((grid) => grid.data === graph)) : []
    return { ...sources, isShared, known, shared, more, problem: isShared ? targets.problemOfAuthority(shared, sources.authorities) : sources.grids.length || (scope === 'selected' && !chosen.size) ? '' : 'No grid of this context contains these substations.' }
  }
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
      const places = (await Promise.all(sourcesOf(classes, graphs, 'Location').map((source) => ask(objectPositionsQuery(source))))).flat()
      const substations = scope === 'all' ? null : [...chosen]
      const items = diagrams.drawGrid(structure, infoOf, { substations, isDetailed, positions: readPositions(places, new Set(structure.substations)) })
      const points = items.reduce((sum, item) => sum + item.points.length, 0)
      if (points > MAX_POINTS) throw new Error(`The diagram would have ${points.toLocaleString('en')} points. The limit is ${MAX_POINTS.toLocaleString('en')}. Select fewer substations, or do not draw the equipment.`)

      const owner = ownerOf(result)
      const { graph, isNew, model: grid } = owner.isShared ? targets.sharedTargetOf(owner.shared, owner.grids, profile) : { ...targets.targetOf(report.models, owner.grids[0], profile), model: owner.grids[0] }
      const id = diagrams.diagramIdentifier({ graph, substations, isDetailed })
      const statements = diagrams.diagramStatements(items, { id, namespace, name: name.trim() || proposal(result), nameOf: (object) => found.get(object)?.name })
      task = 'Send the diagram …'
      const edit = isEdit(selection) ? { branch: selection.at.slice('branch='.length), into: selection.into } : await startEdit(selection.dataset, branchOf(selection))
      const version = new URLSearchParams({ branch: edit.branch })
      const old = diagrams.readStatements(await query(data.base, version, diagrams.diagramQuery({ namespace, graph, id })))
      const changes = diagrams.differences(graph, old, statements)
      const about = (name) => query(data.base, version, targets.informationQuery(name.replace(/^(cgmes:\w+):/, '$1-info:')))
      const known = owner.isShared || isNew ? await about(graph) : []
      if (known.length) {
        if (owner.isShared && !targets.isOwnedBy(known, owner.shared)) throw new Error(`The data ${graph} belongs to a different authority. Enter a different authority.`)
        if (owner.isShared) changes.unshift(...targets.linkStatements(known, { graph, grids: owner.grids }))
      } else if (owner.isShared || isNew) {
        const [information, profiles] = await Promise.all([about(grid.data), query(data.base, version, targets.profileQuery(profile))])
        if (!profiles.length) throw new Error(`The schema of the profile ${profile} does not contain the identifier of the profile.`)
        const profileIri = profiles[0].profile.value
        changes.unshift(...owner.isShared ? targets.sharedInformation(information, { graph, grids: owner.grids, authority: owner.shared, profile, profileIri })
          : targets.informationStatements(information, { grid: grid.data, graph, profile, profileIri }))
      }
      for (const part of targets.inParts(changes)) await sendChanges(data.base, edit.branch, part, { author: readAuthor(), message: 'Make a diagram' })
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
    {:else if !result.make.isAvailable}<p>{explain(result.make)}</p>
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
        {const owner = $derived(ownerOf(result))}
        {#if owner.isShared}
          <div class="address"><TextInput size="sm" labelText="Authority (MAS) of the shared diagram" list="common-authorities" value={owner.shared} on:input={(event) => { authority = event.detail ?? '' }} /></div>
          <datalist id="common-authorities">{#each owner.known as item (item)}<option value={item}></option>{/each}</datalist>
          <p class="quiet">The diagram shows the grids of {owner.authorities.map(model.showAuthority).join(', ')}. Thus it is common data with an authority of its own. The permissions for this authority decide who sees the diagram and the names in it.</p>
          {#if owner.more.length}<p class="problem" role="status">This authority has shared diagrams that also use {owner.more.join(', ')}. All diagrams of one authority are one model. A context shows them only if it contains all of these grids. For an independent diagram, enter a different authority.</p>{/if}
        {:else if result.grids.length > 1 && owner.authorities.length}<p class="quiet">The diagram belongs to {model.showAuthority(owner.authorities[0])}, because all of its substations are in this grid.</p>{/if}
        {#if owner.problem}<p class="problem" role="status">{owner.problem}</p>{/if}
        <TextInput size="sm" labelText="Name" placeholder={proposal(result)} bind:value={name} />
        <div class="row"><Button size="small" type="submit" disabled={Boolean(task) || (scope === 'selected' && !chosen.size) || Boolean(owner.problem)}>Make the diagram</Button>
          {#if task}<InlineLoading description={task} />{/if}</div>
        {#if problem}<Problem error={problem} />{/if}
      </form>
    {/if}
  {/snippet}
</Loader>
