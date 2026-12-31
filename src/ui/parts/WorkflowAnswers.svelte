<script>
  import { Button, Checkbox, TextInput } from 'carbon-components-svelte'
  import { tick } from 'svelte'
  import { counted } from '../lib/names.js'
  import * as draft from '../lib/workflowdraft.js'
  import WorkflowName from './WorkflowName.svelte'
  /**
   * The possible answers of a check. The module decides their short names.
   * @param problems what the fields show, with the refused names
   * @param onrefuse gets the member, the refused text and the reason. Without a reason, there is no refused text any more.
   */
  let { definition, step, problems, onchange, onrefuse } = $props()
  const hasProblem = $derived(problems.some(({ member }) => member.startsWith('answers')))
  // svelte-ignore state_referenced_locally
  let isOpen = $state(!step.answers.length)
  $effect(() => { if (hasProblem) isOpen = true })
  let part = $state.raw(null)
  const change = (index, value, group) => onchange(draft.changeAnswer(definition, step.id, index, value), group)
  /** @param number the position on the page */
  async function focusAnswer(number, isNew = false) {
    await tick()
    const field = part.querySelectorAll('fieldset')[number]?.querySelector('input') ?? part.querySelector('[data-add]')
    field?.focus()
    if (isNew) field?.select?.()
  }
  function add() {
    const count = step.answers.length
    onchange(draft.addAnswer(definition, step.id))
    focusAnswer(count, true)
  }
  function remove(index, number) {
    onrefuse('answers')
    onchange(draft.removeAnswer(definition, step.id, index))
    focusAnswer(number)
  }
  function rename(index, name, old) {
    const reason = name === old ? '' : draft.reasonAgainstAnswerName(step, index, name)
    onrefuse(`answers/${index}/name`, name, reason)
    if (!reason && name !== old) change(index, { name })
  }
</script>

<details bind:open={isOpen} bind:this={part}>
  <summary>{counted(step.answers.length, 'answer')}</summary>
  {#if draft.problemAt(problems, 'answers')}<p class="missing">✖ {draft.problemAt(problems, 'answers')}</p>{/if}
  <p class="quiet">The module gives one of these short names. The run fails if the module gives a different name.</p>
  {#each step.answers as { index, name, text, title, remark }, number (index)}
    {const refusal = $derived(problems.find((item) => item.isRefused && item.member === `answers/${index}/name`))}
    <fieldset class="condition"><legend class="hidden">{title}</legend>
      <TextInput size="sm" labelText="Answer" value={text} placeholder={name} invalid={Boolean(draft.problemAt(problems, `answers/${index}/title`))} invalidText={draft.problemAt(problems, `answers/${index}/title`)} on:input={(event) => change(index, { title: `${event.detail ?? ''}` }, `answer ${step.id} ${index}`)} />
      <WorkflowName label="Short name from the module" value={name} {refusal} problem={draft.problemAt(problems, `answers/${index}/name`)} onrename={(next) => rename(index, next, name)} />
      <Checkbox labelText="Tell this answer at the end, as a remark" checked={remark} on:check={(event) => event.detail !== remark && change(index, { remark: event.detail || undefined })} />
      <Button size="small" kind="ghost" on:click={() => remove(index, number)}>Delete this answer<span class="hidden">{' '}{title}</span></Button>
    </fieldset>
  {/each}
  <Button size="small" kind="ghost" data-add on:click={add}>Add an answer</Button>
</details>
