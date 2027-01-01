<script>
  import { Select, SelectItem } from 'carbon-components-svelte'
  import { clock } from '../lib/clock.svelte.js'
  import { choicesOfTime } from '../lib/contextbar.js'
  /** The selection of the scenario time. It always shows a real time. */
  let { entries, selection, navigate, inline = false } = $props()
  const choices = $derived(choicesOfTime(entries, selection, clock.now))
</script>

{#if choices.length}
  <Select {inline} size="sm" labelText="Scenario time" selected={selection.scenarioTime} on:update={(event) => event.detail !== selection.scenarioTime && navigate({ scenarioTime: event.detail, page: '' })}>
    {#each choices as { time, text } (time)}<SelectItem value={time} {text} />{/each}
  </Select>
{/if}
