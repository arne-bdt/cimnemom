<script>
  import { timesOf } from '../lib/calculations.js'
  import { withTime } from '../lib/model.js'
  import GridState from '../parts/GridState.svelte'
  let { selection, data, navigate } = $props()
  const all = $derived(timesOf(selection, data.entries))
  /** A new selection of the authorities or of the version is a new content. */
  const key = $derived(JSON.stringify([selection.at, selection.mas, selection.scenarioTime, selection.start, selection.version]))
</script>

<svelte:head><title>Loadings and voltages – {selection.dataset} – cimnemom</title></svelte:head>
<h1>Loadings and voltages</h1>
{#key key}<GridState {data} {selection} {navigate} times={all.length ? all : ['']} selected={withTime(selection, data.entries).scenarioTime} />{/key}
