<script>
  // [impl->dsn~ui-missing-inputs~3]
  import { localName } from '@cimnemom/cim'
  import { NO_DETAILS, writeSelection } from '../lib/model.js'
  import { counted, readable } from '../lib/names.js'
  import { dataText, placeOf } from '../lib/places.js'
  import { missingText, profilesOf, readMissing, sortedTypes, substitutesOf } from '../lib/studies.js'
  import { openContext, readNames } from '../lib/view.js'
  import Loader from './Loader.svelte'
  import ObjectLink from './ObjectLink.svelte'
  import Substitutes from './Substitutes.svelte'
  import Time from './Time.svelte'
  /**
   * What a calculation in this study misses: first one line with the state, and then each thing with a link to the place where the user can complete it.
   * @param given the report about a result that exists already. Without it, the part is about the next calculation.
   * @param times the number of times with a problem, if the result has many of them
   */
  let { selection, data, given = null, times = '' } = $props()
  const MOST = 10
  let isOpen = $state(false)
  let all = $state.raw([])
  const load = $derived.by(() => {
    const [now, wanted, known] = [data, selection, given]
    if (known) return async () => known
    return (signal) => readMissing(wanted, now, signal)
  })
  const link = (change) => writeSelection({ ...selection, ...NO_DETAILS, ...change })
  /** The data of a model in words, for example "SSH of belgovia" */
  const nameOf = (graph) => dataText(placeOf(graph, data.entries))
  const userOf = (model) => { const entry = data.entries.find((item) => item.data.model === model); return entry ? nameOf(entry.data.data) : model }
  /** The names need more requests. Thus the page reads them only for a user who opens the list. */
  const loadNames = (report) => async (signal) => {
    const context = await openContext(data, { ...selection, scenarioTime: report.scenarioTime ?? selection.scenarioTime }, signal)
    return readNames(context, report.withoutValues.flatMap(({ objects }) => objects))
  }
</script>

<Loader {load} title="The page cannot examine if data is missing for a calculation">
  {#snippet children(report)}
    {#if !given}<Substitutes groups={substitutesOf([report])} />{/if}
    {#snippet state()}
      {#if given}<strong class="outdated"><span aria-hidden="true">▲</span> Calculated without: {missingText(report)}{times && `, ${times}`}</strong>
      {:else if report.isComplete}<strong class="good"><span aria-hidden="true">✓</span> Ready for a calculation</strong>
      {:else}<span><strong class="missing"><span aria-hidden="true">✖</span> Missing for a calculation:</strong> {missingText(report)}</span>{/if}
      {#if report.outdated.length}<span class="outdated"><span aria-hidden="true">▲</span> {counted(report.outdated.length, 'model')} older, but usable</span>{/if}
      {#if report.limited}<span class="outdated"><span aria-hidden="true">▲</span> You cannot read all data</span>{/if}
      {#if report.scenarioTime && (!given || times)}<span class="quiet">{#if given}for example at{' '}{/if}<Time time={report.scenarioTime} /></span>{/if}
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
              {#each sortedTypes(report.withoutValues) as { type, profile, count, objects } (`${profile} ${type}`)}
                {const shown = $derived(all.includes(`${profile} ${type}`) ? objects : objects.slice(0, MOST))}
                <h3>{readable(localName(type))} <span class="quiet">{count.toLocaleString('en')} without {profile}</span></h3>
                <ul class="pages">{#each shown as iri (iri)}<li><ObjectLink selection={{ ...selection, scenarioTime: report.scenarioTime ?? selection.scenarioTime }} object={names.get(iri) ?? { iri, name: '' }} /></li>{/each}</ul>
                {#if shown.length < objects.length}<p><button type="button" class="plain" onclick={() => { all = [...all, `${profile} ${type}`] }}>Show {objects.length}</button></p>
                {:else if objects.length < count}<p class="quiet">The list shows {objects.length} of {counted(count, 'object')}.</p>{/if}
              {/each}{/snippet}</Loader>{/if}
          {#if report.outdated.length}<h3>Older, but usable</h3>
            <ul>{#each report.outdated as { data: graph, uses } (graph)}<li>{nameOf(graph)} <span class="quiet">is older than {uses.map(nameOf).join(', ') || 'data that it uses'}</span></li>{/each}</ul>
            {/if}
        {/if}
      </details>
    {/if}
  {/snippet}
</Loader>
