<script>
  // [impl->dsn~ui-delivery~1]
  import { Button } from 'carbon-components-svelte'
  import * as deliveries from '../lib/deliveries.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import ArchivePage from '../parts/ArchivePage.svelte'
  import DeliverySet from '../parts/DeliverySet.svelte'
  import Loader from '../parts/Loader.svelte'
  let { selection, data, navigate } = $props()
  const step = $derived(deliveries.stepOf(selection.step))
  const length = $derived(deliveries.minutesOf(step) * 60_000)
  const isKnown = $derived(Boolean(selection.authority) && !Number.isNaN(Date.parse(selection.time)))
  const timeAfter = (count) => new Date(Date.parse(selection.time) + count * length).toISOString().replace('.000Z', 'Z')
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: selection.archive, day: selection.day, days: selection.days, step: selection.step, authority: selection.authority, time: selection.time, ...change })
  const unit = $derived(step === 'PT1H' ? 'hour' : 'time')
  const name = $derived(model.showAuthority(selection.authority))
</script>

<svelte:head><title>{name || 'One hour'} – Deliveries – cimnemom</title></svelte:head>

<ArchivePage {selection} {data} {navigate} title={name ? `Deliveries of ${name}` : 'One hour'}>
  {#snippet children(archive)}
    {#if !isKnown}<p>Select an hour in the <a href={link({ view: 'deliveries' })}>week</a>.</p>
    {:else}
      <div class="filter">
        <Button kind="ghost" size="small" href={link({ view: 'deliveries' })}>Back to the week</Button>
        <Button kind="ghost" size="small" href={link({ time: timeAfter(-1) })}>‹ Previous {unit}</Button>
        <Button kind="ghost" size="small" href={link({ time: timeAfter(1) })}>Next {unit} ›</Button>
      </div>
      <h2>{model.showPeriod({ from: selection.time, until: timeAfter(1) }).replace(/^from /, '')}</h2>
      <Loader load={(signal) => deliveries.readHour(archive.name, selection.authority, selection.time, step, signal)} title="The deliveries did not load">
        {#snippet children({ groups, sets })}
          {#if !sets.length}<p>There is no delivery for this {unit}. An import that is open or that failed has no deliveries. The <a href={link({ view: 'deliveries' })}>week</a> names the imports with files whose time is not known. <a href={link({ view: 'imports' })}>See the imports</a></p>
          {:else}
            <p>{counted(sets.length, 'delivery', 'deliveries')}{groups.length > 1 ? `, for ${counted(groups.length, 'period')}` : ''}. {#if !sets.some(({ isApplied }) => isApplied)}<strong class="missing">No delivery is usable.</strong>{/if}</p>
          {/if}
          {#each groups as { start, end, sets: list } (`${start} ${end}`)}
            <section aria-label={model.showPeriod({ from: start, until: end })}>
              {#if groups.length > 1 || start !== selection.time || end !== timeAfter(1)}<p><strong>Valid {model.showPeriod({ from: start, until: end })}</strong></p>{/if}
              {#each list as set, i (set.id)}<DeliverySet {set} archive={archive.name} {selection} isOpen={set.isApplied || i === 0} />{/each}
            </section>
          {/each}
        {/snippet}
      </Loader>
    {/if}
  {/snippet}
</ArchivePage>
