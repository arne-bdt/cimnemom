<script>
  import { titleOfValue } from '../lib/calculations.js'
  import { showNumber } from '../lib/units.js'
  import Hint from './Hint.svelte'
  import Time from './Time.svelte'
  /** The values that a person needs first, for example the number of violated limits. The member "hint" of a value explains how to read it. */
  let { figures } = $props()
</script>

{#if figures.length}
  <dl class="figures">
    {#each figures as { name, value, unit, all, time, isBad, hint } (name)}
      <div class={{ bad: isBad }}><dt>{titleOfValue(name)}{unit ? ` (${unit})` : ''}{#if hint}{' '}<Hint about={name}>{hint}</Hint>{/if}</dt><dd><strong>{showNumber(value)}</strong>{#if all}{' '}<span class="quiet">of {showNumber(all)}</span>{/if}{#if time}<span class="quiet time">at <Time {time} /></span>{/if}</dd></div>
    {/each}
  </dl>
{/if}
