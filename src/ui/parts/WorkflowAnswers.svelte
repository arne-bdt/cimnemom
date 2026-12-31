<script>
  import { Button, Checkbox, TextInput } from 'carbon-components-svelte'
  import { counted } from '../lib/names.js'
  import * as draft from '../lib/workflowdraft.js'
  /** The possible answers of a check. The module decides their short names. */
  let { definition, step, onchange } = $props()
  // svelte-ignore state_referenced_locally
  const isOpen = !step.answers.length
  const change = (index, value, group) => onchange(draft.changeAnswer(definition, step.id, index, value), group)
</script>

<details open={isOpen}>
  <summary>{counted(step.answers.length, 'answer')}</summary>
  <p class="quiet">The module gives one of these short names as its answer.</p>
  {#each step.answers as { name, title, remark }, index (index)}
    <fieldset class="condition"><legend class="hidden">{title}</legend>
      <TextInput size="sm" labelText="Answer" value={title} on:input={(event) => change(index, { title: `${event.detail ?? ''}` }, `answer ${step.id} ${index}`)} />
      <TextInput size="sm" labelText="Short name from the module" value={name} on:input={(event) => change(index, { name: `${event.detail ?? ''}`.trim() }, `answer name ${step.id} ${index}`)} />
      <Checkbox labelText="Tell this answer at the end, as a remark" checked={remark} on:check={(event) => event.detail !== remark && change(index, { remark: event.detail || undefined })} />
      <Button size="small" kind="ghost" on:click={() => onchange(draft.removeAnswer(definition, step.id, name))}>Delete this answer<span class="hidden">{' '}{title}</span></Button>
    </fieldset>
  {/each}
  <Button size="small" kind="ghost" on:click={() => onchange(draft.addAnswer(definition, step.id))}>Add an answer</Button>
</details>
