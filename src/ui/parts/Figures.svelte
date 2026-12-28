<script>
  import { showNumber } from '../lib/units.js'
  import Time from './Time.svelte'
  /** The values that a person needs first, for example the number of violated limits. */
  let { figures } = $props()
</script>

{#if figures.length}
  <dl class="figures">
    {#each figures as { name, value, unit, all, time, isBad } (name)}
      <div class={{ bad: isBad }}><dt>{name}{unit ? ` (${unit})` : ''}</dt><dd><strong>{showNumber(value)}</strong>{#if all}{' '}<span class="quiet">of {showNumber(all)}</span>{/if}{#if time}<span class="quiet time">at <Time {time} /></span>{/if}</dd></div>
    {/each}
  </dl>
{/if}
