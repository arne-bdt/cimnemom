<script>
  import { Button, Checkbox, Select, SelectItem } from 'carbon-components-svelte'
  import { tick } from 'svelte'
  import * as draft from '../lib/workflowdraft.js'
  /** After which steps a step starts, and for which of their results. The arrows of the diagram show the same. */
  let { definition, step, steps, problems, onchange } = $props()
  const conditions = $derived(draft.conditionsIn(step))
  /** A step without a condition has the same field, thus the field stays when the user selects the first step before it. */
  const rows = $derived(conditions.length ? conditions : [{ item: null, index: 0 }])
  /** A step cannot wait for itself. Thus the steps after it are not in the list. */
  const possible = $derived.by(() => { const later = draft.stepsAfter(steps, step.id); return steps.filter(({ id }) => !later.has(id)) })
  const free = $derived(possible.filter(({ id }) => !conditions.some(({ item }) => item.step === id)))
  function select(index, item, next) {
    if (next === (item?.step ?? '')) return
    // The results of a different step are different. Thus the usual ones apply again.
    onchange(!item ? draft.addCondition(definition, step.id, next) : next ? draft.changeCondition(definition, step.id, index, { on: undefined, ...draft.usualCondition(steps, next) }) : draft.removeCondition(definition, step.id, index))
  }
  /** The used button possibly disappears, thus the focus goes to a field "After the step". */
  async function changeAndFocus(next, number) {
    onchange(next)
    await tick()
    ;[...document.querySelectorAll('select[data-after]')].at(number)?.focus()
  }
  const problemOf = (index, member, number) => draft.problemAt(problems, `after/${index}/${member}`) || (member === 'step' && !number ? draft.problemAt(problems, 'after') : '')
</script>

{#each rows as { item, index }, number (index)}
  {const old = $derived(typeof item?.step === 'string' ? item.step : '')}
  {const other = $derived(item && steps.find(({ id }) => id === old))}
  {const problem = $derived(problemOf(index, 'step', number))}
  {const onProblem = $derived(problemOf(index, 'on'))}
  <div class="condition">
    <Select size="sm" data-after labelText={number ? 'And after the step' : 'After the step'} selected={old} invalid={Boolean(problem)} invalidText={problem} on:update={(event) => select(index, item, event.detail)}>
      {#if conditions.length < 2}<SelectItem value="" text="the start of the workflow" />{/if}
      {#if item && !possible.some(({ id }) => id === old)}<SelectItem value={old} text={other ? `${other.title} (it also waits for this step)` : `${old} (this step does not exist)`} />{/if}
      {#each possible.filter(({ id }) => id === old || free.some((step) => step.id === id)) as { id, title } (id)}<SelectItem value={id} text={title} />{/each}
    </Select>
    {#if other && !draft.isPlain(item, other)}
      <fieldset aria-describedby={onProblem ? `on-problem-${index}` : undefined}><legend class="bx--label">Start for these answers</legend>
        {#each draft.choicesOf(item, other) as { name, title, isChosen } (name)}<Checkbox labelText={title} checked={isChosen} on:check={(event) => event.detail !== isChosen && onchange(draft.changeCondition(definition, step.id, index, { on: draft.onAfter(item, other, name, event.detail) }))} />{/each}
        {#if onProblem}<p class="missing" id={`on-problem-${index}`}>✖ {onProblem}</p>{/if}
      </fieldset>
    {:else if other}
      <Select size="sm" labelText="Start" selected={draft.startOf(item)} invalid={Boolean(onProblem)} invalidText={onProblem} on:update={(event) => event.detail !== draft.startOf(item) && onchange(draft.changeCondition(definition, step.id, index, { on: draft.onFor(event.detail) }))}>
        {#each draft.STARTS as [value, text] (value)}<SelectItem {value} {text} />{/each}
      </Select>
    {:else if onProblem}<p class="missing">✖ {onProblem}</p>{/if}
    {#if conditions.length > 1}<Button size="small" kind="ghost" on:click={() => changeAndFocus(draft.removeCondition(definition, step.id, index), 0)}>Do not wait for this step<span class="hidden">{': '}{other?.title ?? old}</span></Button>{/if}
  </div>
{/each}
{#if conditions.length && free.length}<p><button type="button" class="plain" onclick={() => changeAndFocus(draft.addCondition(definition, step.id, free.at(-1).id), -1)}>Wait for one more step</button></p>{/if}
