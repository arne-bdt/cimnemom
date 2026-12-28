<script>
  import { Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { read } from '../lib/api.js'
  import { changesOf, namesAt } from '../lib/changes.js'
  import * as model from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { compareChanges } from '../lib/scenarios.js'
  import { localName, profileOf } from '@cimnemom/cim'
  import { inParallel } from '../lib/tasks.js'
  import Loader from '../parts/Loader.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import PropertyTable from '../parts/PropertyTable.svelte'
  let { selection, data, navigate } = $props()
  const MAX_OBJECTS = 200
  let isAll = $state(false)

  /** The changes of a scenario since its first commit. This commit is the only one that contains the origin. */
  async function changesOfScenario(dataset, at, signal) {
    const base = `/${encodeURIComponent(dataset)}`
    const version = model.versionParameters(at)
    const history = await read(`${base}/version/history?${new URLSearchParams([...version, ['graph', 'cgmes:scenario'], ['limit', '1000']])}`, signal)
    const result = await changesOf(base, version, history.at(-1).id, signal)
    if (!result.changes) throw new Error(`The scenario ${dataset} has too many changes for a list.`)
    return { base, ...result }
  }

  const load = $derived.by(() => {
    const [{ dataset, datasets, schema }, { at, with: other }] = [data, selection]
    return async (signal) => {
      const origin = await read(`/${encodeURIComponent(dataset)}/scenario`, signal).catch((error) => { if (error.code !== 'not_found') throw error })
      if (!origin) return { isOther: true }
      const rest = datasets.filter((item) => item !== dataset)
      const answers = await inParallel(rest.map((item) => () => read(`/${encodeURIComponent(item)}/scenario`, signal)))
      const others = answers.map((answer) => answer.value).filter((item) => item?.source === origin.source)
      const wanted = others.find((item) => item.name === other)
      const sides = await Promise.all([changesOfScenario(dataset, at, signal), ...wanted ? [changesOfScenario(wanted.name, '', signal)] : []])
      const objects = compareChanges(sides[0].changes, sides[1]?.changes ?? [])
      const classes = await schema()
      // The first version has the names of deleted objects, and the newest versions have the names of new objects.
      const names = await Promise.all(sides.flatMap((side) => [side.common, side.commit].map((commit) => namesAt(side.base, commit, objects.slice(0, 1000), classes, signal))))
      const nameOf = (iri) => names.map((map) => map.get(iri)).filter(Boolean).at(-1)
      return { origin, others, wanted, names: new Map(names.flatMap((map) => [...map])), objects: objects.map((object) => ({ ...object, name: nameOf(object.iri)?.name ?? '', type: nameOf(object.iri)?.type ?? '' })) }
    }
  })
  const visible = (objects, wanted) => objects.map((object) => ({ ...object, properties: object.properties.filter((item) => isAll || !wanted || item.isDifferent) })).filter((object) => object.properties.length)
</script>

<svelte:head><title>Compare – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Compare</h1>
<PageParts {selection} />
<Loader {load} title="The comparison did not load">
  {#snippet children({ isOther, origin, others, wanted, names, objects })}
    {#if isOther}<p role="status">The dataset {data.dataset} is not a scenario. Open a scenario to compare it with its start or with a different scenario. <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'scenarios' })}>Show the scenarios</a></p>
    {:else}
    <h2>Scenario {data.dataset}</h2>
    {const list = $derived(visible(objects, wanted))}
    <p>This scenario was made from {origin.source}, commit {origin.sourceCommit.slice(-8)}.</p>
    <Select inline size="sm" labelText="Compare with" selected={wanted?.name ?? ''} on:update={(event) => event.detail !== (wanted?.name ?? '') && navigate({ with: event.detail })}>
      <SelectItem value="" text={`the data from ${origin.source} at the start`} />
      {#each others as item (item.name)}<SelectItem value={item.name} text={`the scenario ${item.name}`} />{/each}
    </Select>
    {#if wanted}
      <Checkbox labelText="Also show equal changes" bind:checked={isAll} />
      {#if wanted.sourceCommit !== origin.sourceCommit}<p class="problem">The two scenarios were made from different versions of {origin.source}. This page shows only the changes in the scenarios.</p>{/if}
    {/if}
    <p role="status">{list.length ? `${counted(list.length, 'object is', 'objects are')} different.` : 'There are no differences.'}</p>
    {#if list.length > MAX_OBJECTS}<p>These are the first {MAX_OBJECTS} objects.</p>{/if}
    {#each list.slice(0, MAX_OBJECTS) as object (`${object.graph} ${object.iri}`)}
      <h3><a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, ...model.contextOf(data.entries, object.graph), view: 'object', object: object.iri })}>{object.name || localName(object.iri)}</a> <span class="quiet">{object.type ? readable(object.type) : ''}</span></h3>
      <p class="quiet"><code>{object.graph}</code></p>
      <PropertyTable label={`Differences of ${object.name || object.iri}`} profile={profileOf(object.graph)} properties={object.properties} sides={[['before', 'At the start'], ['here', data.dataset], ...wanted ? [['there', wanted.name]] : []]} {names} />
    {/each}
    {/if}
  {/snippet}
</Loader>
