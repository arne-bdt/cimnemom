<script>
  import { Button, Checkbox, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { showAuthority } from '../lib/model.js'
  import { nameOfRule } from '../lib/rules.js'
  import * as draft from '../lib/workflowdraft.js'
  import { taskText } from '../lib/workflows.js'
  import Parameters from './Parameters.svelte'
  import TimeField from './TimeField.svelte'
  import WorkflowAnswers from './WorkflowAnswers.svelte'
  import WorkflowConditions from './WorkflowConditions.svelte'
  import WorkflowName from './WorkflowName.svelte'
  /**
   * The form for one step. It shows only the members that the task uses.
   * @param facts    { options, modules, ruleSets, authorities, workflows } from the service
   * @param onchange gets the new definition, and a group for "Undo"
   * @param problems the problems of this step, with the refused names
   * @param onrename gets the new identifier of the step
   * @param onrefuse gets the member, the text and the reason if a text cannot be a name
   * @param onadd    goes to the buttons for a new step
   */
  let { definition, step, steps, tasks, facts, problems, onchange, onrename, onrefuse, onadd, ondelete } = $props()
  const { own, id } = $derived(step)
  const { options, modules, ruleSets, authorities } = $derived(facts)
  const uses = (member) => draft.usesMember(options, step, member)
  /** The two values for a field with an incorrect content */
  const marked = (member) => { const text = draft.problemAt(problems, member); return { invalid: Boolean(text), invalidText: text } }
  // A problem in the closed part would not be visible.
  const hasMore = $derived(problems.some(({ member }) => /^(id|authorities|status\/\w+)$/.test(member)))
  let isMore = $state(false)
  $effect(() => { if (hasMore) isMore = true })
  function changeTask(task) {
    onrefuse('answers')
    onchange(draft.changeTask(definition, step, task, tasks, facts))
  }
  const isCopy = $derived(step.task === draft.COPY)
  const choices = $derived(tasks.filter(({ task }) => task !== draft.COPY))
  const others = $derived(choices.filter((item) => item.task !== step.task && item.name === choices.find(({ task }) => task === step.task)?.name))
  const silent = $derived(draft.silentModules(modules))
  const module = $derived(modules.find(({ name, available }) => available && name === step.task.split('/')[0]))
  const parameters = $derived(draft.parametersOf(definition, step, module))
  const set = (change, group) => onchange(draft.setValue(definition, id, change), group && `${group} ${id}`)
  const names = $derived(own.status && typeof own.status === 'object' ? own.status : {})
  const setName = (end, text) => { const status = draft.withMembers(names, { [end]: text || undefined }); set({ status: Object.keys(status).length ? status : undefined }, `name ${end}`) }

  // Each of these values is a constant, a question at the start, or absent.
  const ASK = '?'
  const kindOf = (value) => value === undefined ? '' : draft.inputOf(definition, value) ? ASK : typeof value === 'string' ? value : JSON.stringify(value)
  const questionText = (value) => { const input = draft.inputOf(definition, value); return `ask at the start${input ? `: ${input.title ?? input.name}` : ''}` }
  const ruleSet = $derived(own.parameters?.ruleSet)
  const isMany = $derived(Array.isArray(own.authorities))
  const allAuthorities = $derived([...new Set([...authorities, ...isMany ? own.authorities.filter((name) => typeof name === 'string') : []])])
</script>

<div data-first><TextInput size="sm" labelText="Title" {...marked('title')} value={typeof own.title === 'string' ? own.title : ''} on:input={(event) => set({ title: `${event.detail ?? ''}` }, 'title')} /></div>
{#if isCopy}<p class="fact"><span class="bx--label">Task</span>{taskText(step.task)}. The step is always the first one.</p>
{:else}
  <Select size="sm" labelText="Task" {...marked('task')} selected={step.task} helperText={others.length ? `Also available: ${others.map(({ text }) => text).join(', ')}` : ''}
    on:update={(event) => event.detail !== step.task && changeTask(event.detail)}>
    {#if !choices.some(({ task }) => task === step.task)}<SelectItem value={step.task} text={step.task ? `${taskText(step.task)} (not available here)` : 'Select a task'} />{/if}
    {#each choices as { task, text } (task)}<SelectItem value={task} {text} />{/each}
  </Select>
{/if}
{#if !isCopy || step.after.length}<WorkflowConditions {definition} {step} {steps} {problems} {onchange} />{/if}

{#if step.task === draft.VALIDATE}
  <Select size="sm" labelText="Rule set" {...marked('parameters/ruleSet')} selected={kindOf(ruleSet)} on:update={(event) => event.detail !== kindOf(ruleSet) && set({ parameters: { ...own.parameters, ruleSet: event.detail } })}>
    {#if ruleSet === undefined}<SelectItem value="" text="Select a rule set" />{:else if kindOf(ruleSet) === ASK}<SelectItem value={ASK} text={questionText(ruleSet)} />
    {:else if !ruleSets.some(({ name }) => name === ruleSet)}<SelectItem value={kindOf(ruleSet)} text={`${kindOf(ruleSet)} (not in this dataset)`} />{/if}
    {#each ruleSets as rule (rule.name)}<SelectItem value={rule.name} text={nameOfRule(rule)} />{/each}
  </Select>
{/if}
{#if uses('answers')}{#key step.task}<WorkflowAnswers {definition} {step} {problems} {onchange} {onrefuse} />{/key}{/if}
{#if uses('resultAuthority')}
  {const value = $derived(own.resultAuthority)}
  <Select size="sm" labelText="Authority of the result" {...marked('resultAuthority')} selected={kindOf(value)} on:update={(event) => event.detail !== kindOf(value) && (event.detail === ASK ? onchange(draft.askAtStart(definition, id, 'resultAuthority')) : set({ resultAuthority: event.detail || undefined }))}>
    <SelectItem value={ASK} text={questionText(value)} />
    <SelectItem value="" text="the only authority of the data" />
    {#each [...new Set([...authorities, ...value !== undefined && kindOf(value) !== ASK ? [kindOf(value)] : []])] as authority (authority)}<SelectItem value={authority} text={showAuthority(authority)} />{/each}
  </Select>
{/if}
{#if uses('require')}
  {const isKnown = $derived([undefined, 'ALL', 'ONE'].includes(own.require))}
  <Select size="sm" labelText="Successful if" {...marked('require')} selected={isKnown ? own.require ?? 'ALL' : kindOf(own.require)} on:update={(event) => event.detail !== (own.require ?? 'ALL') && set({ require: event.detail === 'ALL' ? undefined : event.detail })}>
    {#if !isKnown}<SelectItem value={kindOf(own.require)} text={`${kindOf(own.require)} (not known)`} />{/if}
    <SelectItem value="ALL" text="all scenario times have a solution" /><SelectItem value="ONE" text="one scenario time has a solution" />
  </Select>
{/if}
<div class="three">
  <TextInput size="sm" labelText="Attempts" {...marked('attempts')} value={own.attempts === undefined ? '' : `${own.attempts}`} placeholder={`usually ${options.attempts}`} inputmode="numeric"
    on:input={(event) => { const text = `${event.detail ?? ''}`.trim(); set({ attempts: !text ? undefined : /^\d{1,9}$/.test(text) ? Number(text) : text }, 'attempts') }} />
  {#if own.pause !== undefined || own.attempts > 1}<TimeField label="Pause" value={own.pause} usual={options.pause} problem={draft.problemAt(problems, 'pause')} onchange={(pause) => set({ pause }, 'pause')} />{/if}
  <TimeField label="Time limit" value={own.timeLimit} usual={options.timeLimit} problem={draft.problemAt(problems, 'timeLimit')} onchange={(timeLimit) => set({ timeLimit }, 'limit')} />
</div>
{#if step.task !== draft.VALIDATE && parameters.form?.parameters.length}
  {#key step.task}<Parameters module={parameters.form} values={parameters.values} onchange={(next) => onchange(draft.setParameters(definition, step, parameters, next), `parameters ${id}`)} />{/key}
{/if}
{#if step.task !== draft.VALIDATE && parameters.others.length}
  <ul class="plain-list">{#each parameters.others as { name, title, input, text } (name)}<li>{title}: {input ? `ask at the start: ${input.title ?? input.name}` : text} <button type="button" class="plain" onclick={() => onchange(draft.removeParameter(definition, step, name))}>Use the usual value<span class="hidden">{' '}for {title}</span></button></li>{/each}</ul>
{/if}
<details bind:open={isMore}>
  <summary>More</summary>
  {#if uses('authorities')}
    <Select size="sm" labelText="Authorities" {...marked('authorities')} selected={isMany ? 'these' : kindOf(own.authorities)} on:update={(event) => { const kind = isMany ? 'these' : kindOf(own.authorities); if (event.detail !== kind) { if (event.detail === ASK) onchange(draft.askAtStart(definition, id, 'authorities')); else set({ authorities: event.detail === 'these' ? authorities.slice(0, 1) : undefined }) } }}>
      <SelectItem value="" text="all" /><SelectItem value="these" text="only these" /><SelectItem value={ASK} text={questionText(own.authorities)} />
      {#if own.authorities !== undefined && !isMany && kindOf(own.authorities) !== ASK}<SelectItem value={kindOf(own.authorities)} text={`${kindOf(own.authorities)} (not known)`} />{/if}
    </Select>
    {#if isMany}<fieldset><legend class="hidden">Selected authorities</legend>{#each allAuthorities as authority (authority)}{const isChosen = $derived(own.authorities.includes(authority))}<Checkbox labelText={showAuthority(authority)} checked={isChosen} on:check={(event) => event.detail !== isChosen && set({ authorities: event.detail ? [...own.authorities, authority] : own.authorities.filter((name) => name !== authority) })} />{/each}</fieldset>{/if}
  {/if}
  {#if uses('status')}
    <TextInput size="sm" labelText="Text after a success" {...marked('status/done')} placeholder="successful" value={names.done ?? ''} on:input={(event) => setName('done', `${event.detail ?? ''}`)} />
    <TextInput size="sm" labelText="Text after a failure" {...marked('status/failed')} placeholder="failed" value={names.failed ?? ''} on:input={(event) => setName('failed', `${event.detail ?? ''}`)} />
  {/if}
  {#if silent.length && !isCopy}<p class="quiet">Modules without an answer now: {silent.join(', ')}. Their tasks are not in the field "Task".</p>{/if}
  <WorkflowName label="Short name" helper="For programs" value={typeof own.id === 'string' ? own.id : ''} refusal={problems.find(({ isRefused, member }) => isRefused && member === 'id')} problem={draft.problemAt(problems, 'id')} {onrename} />
</details>
<div class="row">
  <Button size="small" kind="ghost" on:click={onadd}>Add a step after this one</Button>
  <Button size="small" kind="danger-ghost" on:click={ondelete}>Delete the step</Button>
</div>
