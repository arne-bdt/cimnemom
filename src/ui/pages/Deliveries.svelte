<script>
  // [impl->dsn~ui-deliveries~1]
  import { Button, Select, SelectItem } from 'carbon-components-svelte'
  import * as deliveries from '../lib/deliveries.js'
  import { limits } from '../lib/limits.js'
  import * as model from '../lib/model.js'
  import { uploads } from '../lib/uploads.svelte.js'
  import ArchivePage from '../parts/ArchivePage.svelte'
  import Loader from '../parts/Loader.svelte'
  import NewerImports from '../parts/NewerImports.svelte'
  import Week from '../parts/Week.svelte'
  let { selection, data, navigate } = $props()

  /** The page examines so many imports for the message about data that is not in the week. */
  const RECENT = 100
  const days = $derived(deliveries.daysOf(selection.days))
  const step = $derived(deliveries.stepOf(selection.step))
  const wanted = $derived(deliveries.isDay(selection.day) ? selection.day : '')
  const today = deliveries.dayOf(new Date().toISOString())
  const archive = $derived(deliveries.archiveOf(data.archives, selection.archive)?.name)
  const load = $derived.by(() => {
    void uploads.count
    const [name, count, size, first] = [archive, days, step, wanted]
    return async (signal) => {
      const limit = Math.min(RECENT, limits().maxImports)
      const [imports, near] = await Promise.all([deliveries.readImports(name, limit, null, signal), first ? null : deliveries.readOverview(name, { ...deliveries.around(today, count), step: 'PT1H' }, signal)])
      const day = first || deliveries.firstDayOf(near, imports, today, count)
      const period = deliveries.periodOf(day, count)
      const overview = await deliveries.readOverview(name, { ...period, step: size }, signal)
      // Without all imports of the period, the message would not be correct.
      const isShort = imports.length >= limit && Date.parse(imports.at(-1).started) > Date.parse(period.from)
      return { day, days: count, step: size, overview, absent: deliveries.notInWeek(imports, period), isShort, limit }
    }
  })
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, archive: selection.archive, days: selection.days, step: selection.step, ...change })
  const show = (change) => navigate({ authority: '', time: '', ...change })
  /** The address of the week keeps the cell, thus the button "Back" of the browser returns to it. */
  function open(day, authority, time) {
    navigate({ day, authority, time }, true)
    navigate({ view: 'delivery', day, authority, time })
  }
  const spanText = $derived(days === 1 ? 'day' : days === 7 ? 'week' : 'period')
</script>

<svelte:head><title>Deliveries – cimnemom</title></svelte:head>

<ArchivePage {selection} {data} {navigate} title="Deliveries">
    <Loader {load} title="The deliveries did not load">
      {#snippet children({ day, days: count, step: size, overview, absent, isShort, limit })}
        <div class="filter week-period">
          <Button kind="ghost" size="small" href={link({ day: deliveries.addDays(day, -count) })}><span aria-hidden="true" title={`Previous ${spanText}`}>‹</span><span class="hidden">Previous {spanText}</span></Button>
          <Button kind="ghost" size="small" href={link({ day: deliveries.addDays(day, count) })}><span aria-hidden="true" title={`Next ${spanText}`}>›</span><span class="hidden">Next {spanText}</span></Button>
          <Button kind="ghost" size="small" href={link({ day: '' })}>Now</Button>
          <div class="bx--form-item inline"><label class="bx--label" for="week-day">First day</label><input class="bx--text-input bx--text-input--sm" id="week-day" type="date" value={day} onchange={(event) => { if (deliveries.isDay(event.currentTarget.value)) show({ day: event.currentTarget.value }) }} /></div>
          <Select inline size="sm" labelText="Period" selected={`${days}`} on:update={(event) => { if (event.detail !== `${days}`) show({ days: event.detail, day }) }}>
            {#each deliveries.PERIODS as [value, text] (value)}<SelectItem value={`${value}`} {text} disabled={!deliveries.isPossible(value, step, limits().maxTimes)} />{/each}
          </Select>
          <Select inline size="sm" labelText="One cell" selected={step} on:update={(event) => { if (event.detail !== step) show({ step: event.detail, day }) }}>
            {#each deliveries.STEPS as [value, text] (value)}<SelectItem {value} {text} disabled={!deliveries.isPossible(days, value, limits().maxTimes)} />{/each}
          </Select>
        </div>
        {#if absent.length || isShort}
          <div class="problem absent" role="status">{#if absent.length}<strong>Not in this table:</strong> {#each absent as { filter, text }, i (filter)}{i ? ', ' : ''}<a href={link({ view: 'imports', state: filter })}>{text}</a>{/each}.
              <span class="quiet">An open or failed import has no deliveries, and no hour shows a file whose time is not known.</span>{/if}
            {#if isShort}<span class="quiet">For this message, the page examined only the newest {limit} imports. <a href={link({ view: 'imports' })}>See all imports</a></span>{/if}
          </div>
        {/if}
        {#if overview.newerImports.count}<div class="problem absent" role="status"><NewerImports newer={overview.newerImports} {selection} /></div>{/if}
        {#if overview.authorities.length}
          {#key `${day} ${count} ${size}`}<Week {overview} step={size} start={{ authority: selection.authority, time: selection.time }} onopen={(authority, time) => open(day, authority, time)} />{/key}
        {:else}
          <p>The archive contains no delivery now. <a href={link({ view: 'imports' })}>See the imports</a></p>
        {/if}
      {/snippet}
    </Loader>
</ArchivePage>
