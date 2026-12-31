<script>
  import { Button, Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import * as draft from '../lib/workflowdraft.js'
  /** After which steps a step starts, and for which of their results. The arrows of the diagram show the same. */
  let { definition, step, steps, onchange } = $props()
  const conditions = $derived(draft.conditionsIn(step))
  /** A step cannot wait for itself. Thus the steps after it are not in the list. */
  const possible = $derived.by(() => { const later = draft.stepsAfter(steps, step.id); return steps.filter(({ id }) => !later.has(id)) })
  const free = $derived(possible.filter(({ id }) => !conditions.some(({ item }) => item.step === id)))
  const select = (index, old, next) => {
    if (next === (old ?? '')) return
    // The results of a different step are different. Thus the usual one applies again.
    onchange(old === null ? draft.addCondition(definition, step.id, next) : next ? draft.changeCondition(definition, step.id, index, { step: next, on: undefined }) : draft.removeCondition(definition, step.id, index))
  }
</script>

{#snippet before(index, old, number)}
  <Select size="sm" labelText={number ? 'And after the step' : 'After the step'} selected={old ?? ''} on:update={(event) => select(index, old, event.detail)}>
    {#if conditions.length < 2}<SelectItem value="" text="the start of the workflow" />{/if}
    {#if old !== null && !possible.some(({ id }) => id === old)}<SelectItem value={old} text={steps.some(({ id }) => id === old) ? `${steps.find(({ id }) => id === old).title} (it also waits for this step)` : `${old} (this step does not exist)`} />{/if}
    {#each possible.filter(({ id }) => id === old || free.some((other) => other.id === id)) as other (other.id)}<SelectItem value={other.id} text={other.title} />{/each}
  </Select>
{/snippet}

{#if !conditions.length}{@render before(0, null, 0)}{/if}
{#each conditions as { item, index }, number (index)}
  {const old = $derived(typeof item.step === 'string' ? item.step : '')}
  {const other = $derived(steps.find(({ id }) => id === old))}
  <div class="condition">
    {@render before(index, old, number)}
    {#if other && !draft.isPlain(item, other)}
      <fieldset><legend class="bx--label">Start for these answers</legend>
        {#each draft.choicesOf(item, other) as { name, title, isChosen } (name)}<Checkbox labelText={title} checked={isChosen} on:check={(event) => event.detail !== isChosen && onchange(draft.changeCondition(definition, step.id, index, { on: draft.onAfter(item, other, name, event.detail) }))} />{/each}
      </fieldset>
    {:else if other}
      <Select size="sm" labelText="Start" selected={draft.startOf(item)} on:update={(event) => event.detail !== draft.startOf(item) && onchange(draft.changeCondition(definition, step.id, index, { on: draft.onFor(event.detail) }))}>
        {#each draft.STARTS as [value, text] (value)}<SelectItem {value} {text} />{/each}
      </Select>
    {/if}
    {#if conditions.length > 1}<Button size="small" kind="ghost" on:click={() => onchange(draft.removeCondition(definition, step.id, index))}>Do not wait for this step</Button>{/if}
  </div>
{/each}
{#if conditions.length && free.length}<p><button type="button" class="plain" onclick={() => onchange(draft.addCondition(definition, step.id, free.at(-1).id))}>Wait for one more step</button></p>{/if}
