<script>
  // [impl->dsn~ui-missing-inputs~1]
  import { localName } from '@cimnemom/cim'
  import { NO_DETAILS, showAuthority, writeSelection } from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { readMissing } from '../lib/studies.js'
  import { openContext, readNames } from '../lib/view.js'
  import Loader from './Loader.svelte'
  import ObjectLink from './ObjectLink.svelte'
  import Time from './Time.svelte'
  /** What a calculation in this study misses: first one line with the state, and then each thing with a link to the place where the user can complete it. */
  let { selection, data } = $props()
  const MOST = 10
  let isOpen = $state(false)
  let all = $state.raw([])
  const load = $derived.by(() => {
    const [now, wanted] = [data, selection]
    return (signal) => readMissing(wanted, now, signal)
  })
  const link = (change) => writeSelection({ ...selection, ...NO_DETAILS, ...change })
  /** The data of a model in words, for example "SSH of belgovia" */
  const nameOf = (graph) => dataText(placeOf(graph, data.entries))
  const userOf = (model) => { const entry = data.entries.find((item) => item.data.model === model); return entry ? nameOf(entry.data.data) : model }
  /** The missing profiles, each with its authorities */
  const profilesOf = (report) => [...Map.groupBy(report.profiles, ({ profile }) => profile)].map(([profile, list]) => ({ profile, owners: list.map(({ mas }) => showAuthority(mas)) }))
  const countOf = (report) => report.withoutValues.reduce((sum, { count }) => sum + count, 0)
  const textOf = (report) => [profilesOf(report).map(({ profile, owners }) => `${profile}${owners.length > 2 ? ` of ${owners.length} authorities` : ` of ${owners.join(' and ')}`}`).join(', '),
    report.models.length && counted(report.models.length, 'model'), countOf(report) && `values of ${counted(countOf(report), 'object')}`].filter(Boolean).join(', ')
  /** The names need more requests. Thus the page reads them only for a user who opens the list. */
  const loadNames = (report) => async (signal) => {
    const context = await openContext(data, { ...selection, scenarioTime: report.scenarioTime ?? selection.scenarioTime }, signal)
    return readNames(context, report.withoutValues.flatMap(({ objects }) => objects))
  }
</script>

<Loader {load} title="The page cannot examine if data is missing for a calculation">
  {#snippet children(report)}
    {#snippet state()}
      {#if report.isComplete}<strong class="good"><span aria-hidden="true">✓</span> Ready for a calculation</strong>
      {:else}<span><strong class="missing"><span aria-hidden="true">✖</span> Missing for a calculation:</strong> {textOf(report)}</span>{/if}
      {#if report.outdated.length}<span class="outdated"><span aria-hidden="true">▲</span> {counted(report.outdated.length, 'model')} for an older grid</span>{/if}
      {#if report.limited}<span class="outdated"><span aria-hidden="true">▲</span> You cannot read all data</span>{/if}
      {#if report.scenarioTime}<span class="quiet"><Time time={report.scenarioTime} /></span>{/if}
    {/snippet}
    {#if report.isComplete && !report.outdated.length}<p class="inputs-state">{@render state()}</p>
    {:else}
      <details class="inputs-state" bind:open={isOpen}>
        <summary>{@render state()}</summary>
        {#if isOpen}
          {#if report.profiles.length}<h3>Data</h3>
            <ul>{#each profilesOf(report) as { profile, owners } (profile)}<li><strong>{profile}</strong> of {owners.join(', ')}</li>{/each}</ul>
            <p><a href={link({ view: 'files' })}>Import files</a></p>{/if}
          {#if report.models.length}<h3>Models that other data names</h3>
            <ul>{#each report.models as { model, neededBy }, i (i)}<li><code>{model}</code> <span class="quiet">for {userOf(neededBy)}</span></li>{/each}</ul>
            <p><a href={link({ view: 'context' })}>Show the context</a></p>{/if}
          {#if report.withoutValues.length}
            <Loader load={loadNames(report)} title="The names of the objects did not load">{#snippet children(names)}
              {#each report.withoutValues as { type, profile, count, objects } (`${profile} ${type}`)}
                {const shown = $derived(all.includes(`${profile} ${type}`) ? objects : objects.slice(0, MOST))}
                <h3>{readable(localName(type))} <span class="quiet">{count.toLocaleString('en')} without {profile}</span></h3>
                <ul class="pages">{#each shown as iri (iri)}<li><ObjectLink selection={{ ...selection, scenarioTime: report.scenarioTime ?? selection.scenarioTime }} object={names.get(iri) ?? { iri, name: '' }} /></li>{/each}</ul>
                {#if shown.length < objects.length}<p><button type="button" class="plain" onclick={() => { all = [...all, `${profile} ${type}`] }}>Show {objects.length}</button></p>
                {:else if objects.length < count}<p class="quiet">The list shows {objects.length} of {counted(count, 'object')}.</p>{/if}
              {/each}{/snippet}</Loader>{/if}
          {#if report.outdated.length}<h3>Made for an older grid</h3>
            <ul>{#each report.outdated as { data: graph, uses } (graph)}<li>{nameOf(graph)} <span class="quiet">is older than {uses.map(nameOf).join(', ') || 'data that it uses'}</span></li>{/each}</ul>
            <p class="quiet">A calculation is possible.</p>{/if}
        {/if}
      </details>
    {/if}
  {/snippet}
</Loader>
