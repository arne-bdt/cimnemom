<script>
  import { Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import * as draft from '../lib/workflowdraft.js'
  import { TYPES } from '../lib/workflows.js'
  import TimeField from './TimeField.svelte'
  /**
   * The form for the workflow itself. It shows while no step is selected.
   * @param canRename the short name of a stored workflow does not change, because its runs, its permissions and its approval use it
   */
  let { definition, options, canRename, problems, ontitle, onchange } = $props()
  const textOf = (value) => typeof value === 'string' ? value : ''
  const questions = $derived(draft.questionsOf(definition))
  /** The two values for a field with an incorrect content */
  const marked = (member) => { const text = draft.problemAt(problems, member); return { invalid: Boolean(text), invalidText: text } }
  // A problem in the closed part would not be visible.
  const hasMore = $derived(problems.some(({ member }) => /^(timeLimit|name|end\/\w+)$/.test(member)))
  let isMore = $state(false)
  $effect(() => { if (hasMore) isMore = true })
  const set = (change, group) => onchange(draft.withMembers(definition, change), group)
  const names = $derived(definition.end && typeof definition.end === 'object' ? definition.end : {})
  const setName = (end, text) => { const next = draft.withMembers(names, { [end]: text || undefined }); set({ end: Object.keys(next).length ? next : undefined }, `end ${end}`) }
  const [isManual, isNewStudy] = $derived([draft.hasTrigger(definition, 'MANUAL'), draft.hasTrigger(definition, draft.NEW_STUDY)])
  const canCopy = $derived(isNewStudy || draft.factsOf(options, draft.COPY)?.types.includes(definition.appliesTo))
</script>

<div data-first><TextInput size="sm" labelText="Title" {...marked('title')} value={textOf(definition.title)} on:input={(event) => ontitle(`${event.detail ?? ''}`)} /></div>
<Select size="sm" labelText="For" {...marked('appliesTo')} selected={textOf(definition.appliesTo)} on:update={(event) => event.detail !== definition.appliesTo && set({ appliesTo: event.detail })}>
  {#if !Object.hasOwn(TYPES, textOf(definition.appliesTo))}<SelectItem value={textOf(definition.appliesTo)} text="Select the type of the data" />{/if}
  {#each Object.entries(TYPES) as [value, { text }] (value)}<SelectItem {value} {text} />{/each}
</Select>
<fieldset aria-describedby={marked('triggers').invalid ? 'start-problem' : undefined}><legend class="bx--label">Start</legend>
  <Checkbox labelText="By a user" checked={isManual} on:check={(event) => event.detail !== isManual && onchange(draft.setTrigger(definition, 'MANUAL', event.detail))} />
  {#if canCopy}<Checkbox labelText="With a new study" helperText="The first step then copies the master data." checked={isNewStudy} on:check={(event) => event.detail !== isNewStudy && onchange(draft.setNewStudy(definition, event.detail))} />{/if}
  {#if marked('triggers').invalid}<p class="missing" id="start-problem">✖ {marked('triggers').invalidText}</p>{/if}
</fieldset>
{#if questions.length}
  <fieldset><legend class="bx--label">Questions at the start</legend>
    {#each questions as { index, name, text } (index)}<TextInput size="sm" hideLabel labelText={`Question ${index + 1}`} value={text} placeholder={name} {...marked(`inputs/${index}/title`)} on:input={(event) => onchange(draft.renameQuestion(definition, index, `${event.detail ?? ''}`), `question ${index}`)} />{/each}
  </fieldset>
{/if}
<details bind:open={isMore}>
  <summary>More</summary>
  <TimeField label="Time limit of a run" value={definition.timeLimit} usual={options.runTimeLimit} problem={draft.problemAt(problems, 'timeLimit')} onchange={(timeLimit) => set({ timeLimit }, 'limit')} />
  {#each [['done', 'Text after a success', 'successful'], ['remarks', 'Text after a success with remarks', 'successful, with remarks'], ['failed', 'Text after a failure', 'failed']] as [end, label, usual] (end)}
    <TextInput size="sm" labelText={label} {...marked(`end/${end}`)} placeholder={usual} value={textOf(names[end])} on:input={(event) => setName(end, `${event.detail ?? ''}`)} />
  {/each}
  <TextInput size="sm" labelText="Short name" {...marked('name')} helperText={canRename ? 'For programs' : 'For programs. To change it, make a copy.'} readonly={!canRename} value={textOf(definition.name)} on:input={(event) => canRename && set({ name: `${event.detail ?? ''}`.trim() }, 'name')} />
</details>
