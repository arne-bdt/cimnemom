<script>
  import { Button } from 'carbon-components-svelte'
  import { clock } from '../lib/clock.svelte.js'
  import { showClock } from '../lib/model.js'
  import { timeOfNow } from '../lib/times.js'
  /**
   * Offers the next period to a user who looks at the time of now. The page does not change without the user.
   * @param show gets the new time
   */
  let { entries, selection, show } = $props()
  const present = $derived(timeOfNow(entries, selection.mas, clock.now))
  /** The time of the page that was the time of now, and the offer that the user closed. */
  let seen = $state('')
  let closed = $state('')
  $effect(() => {
    if (selection.scenarioTime === present) seen = present
    else if (selection.scenarioTime !== seen) seen = ''
  })
</script>

<!-- [impl->dsn~ui-scenario-time~1] -->
{#if seen && seen === selection.scenarioTime && present && present !== seen && present !== closed}
  <div class="editing notice">
    <span role="status">Now is {showClock(present)}. This page shows {showClock(seen)}.</span>
    <Button size="small" on:click={() => show(present)}>Show {showClock(present)}</Button>
    <Button size="small" kind="ghost" on:click={() => { closed = present }}>Not now</Button>
  </div>
{/if}
