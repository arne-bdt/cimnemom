<script>
  import { timesOf } from '../lib/calculations.js'
  import GridState from '../parts/GridState.svelte'
  let { selection, data, navigate } = $props()
  const all = $derived(timesOf(selection, data.entries))
  const times = $derived(all.length ? all : [''])
  /** A new selection of the authorities or of the version is a new content. */
  const key = $derived(JSON.stringify([selection.at, selection.mas, selection.start, selection.version]))
  // The bar and the page show the same time. If the user selects one in the bar, the page goes to it.
  let before = (() => selection.scenarioTime)()
  $effect(() => {
    const { scenarioTime, time } = selection
    if (scenarioTime === before) return
    before = scenarioTime
    if (scenarioTime !== time && times.includes(scenarioTime)) navigate({ time: scenarioTime, day: selection.day === 'all' ? 'all' : '' }, true)
  })
  const place = (change) => navigate({ ...change, ...change.time ? { scenarioTime: change.time } : {} }, true)
</script>

<svelte:head><title>Results – {selection.dataset} – cimnemom</title></svelte:head>
{#key key}<GridState {data} {selection} place={selection} {times} onplace={place} />{/key}
