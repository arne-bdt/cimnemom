<script>
  import { clock, day, period, text } from '../lib/texts.js'

  /** All times of the study. Its width shows how long a time is, and stripes show that data is missing. */
  let { steps, at, select } = $props()
  const length = ({ from, until }) => new Date(until) - new Date(from)
  const missing = (step) => step.missing.length ? text('time.missing', { profiles: step.missing.join(', ') }) : ''
  const shown = $derived(steps.find(({ from }) => from === at))
</script>

{#if steps.length > 1}
  <fieldset class="times">
    <legend class="hidden">{text('time.title')}</legend>
    <div class="steps">
      {#each steps as step (step.from)}
        <label style:flex-grow={length(step)} class={{ gap: step.missing.length }} title="{period(step.from, step.until)} {missing(step)}">
          <input type="radio" name="time" checked={step.from === at} onchange={() => select(step.from)} aria-label="{period(step.from, step.until)} {missing(step)}">
          <span>{missing(step)}</span>
        </label>
      {/each}
    </div>
    <div class="shown"><strong>{day(shown.from)}, {clock(shown.from)}–{clock(shown.until)}</strong> {missing(shown)}</div>
  </fieldset>
{/if}
