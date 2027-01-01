<script>
  import { Button } from 'carbon-components-svelte'
  import { clock } from '../lib/clock.svelte.js'
  import { textsNearNow } from '../lib/contextbar.js'
  import { nowOf } from '../lib/times.js'
  /**
   * Offers the next period to a user who looks at the time of now. The page does not change without the user.
   * @param show gets the new time
   */
  let { entries, selection, show } = $props()
  const found = $derived(nowOf(entries, selection.mas, clock.now))
  const present = $derived(found?.time ?? '')
  /** The time of the page that was the time of now, and the offer that the user closed. */
  let seen = $state('')
  let closed = $state('')
  $effect(() => {
    if (selection.scenarioTime === present) seen = present
    else if (selection.scenarioTime !== seen) seen = ''
  })
</script>

<!-- [impl->dsn~ui-scenario-time~2] -->
{#if seen && seen === selection.scenarioTime && present && present !== seen && present !== closed}
  {const [next, shown] = $derived(textsNearNow([present, seen], found.isLong, clock.now))}
  <div class="editing notice">
    <span role="status">Now is {next}. This page shows {shown}.</span>
    <Button size="small" on:click={() => show(present)}>Show {next}</Button>
    <Button size="small" kind="ghost" on:click={() => { closed = present }}>Not now</Button>
  </div>
{/if}
