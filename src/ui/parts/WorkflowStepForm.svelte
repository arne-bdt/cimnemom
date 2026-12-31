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
  /**
   * The form for one step. It shows only the members that the task uses.
   * @param facts    { options, modules, ruleSets, authorities, workflows } from the service
   * @param onchange gets the new definition, and a group for "Undo"
   * @param onrename gets the new identifier of the step
   */
  let { definition, step, steps, tasks, facts, onchange, onrename, ondelete } = $props()
  const { own, id } = $derived(step)
  const { options, modules, ruleSets, authorities, workflows } = $derived(facts)
  const uses = (member) => draft.usesMember(options, step, member)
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

<div data-first><TextInput size="sm" labelText="Title" value={typeof own.title === 'string' ? own.title : ''} on:input={(event) => set({ title: `${event.detail ?? ''}` }, 'title')} /></div>
{#if isCopy}<p class="fact"><span class="bx--label">Task</span>{taskText(step.task)}. The step is always the first one.</p>
{:else}
  <Select size="sm" labelText="Task" selected={step.task} helperText={others.length ? `Also available: ${others.map(({ text }) => text).join(', ')}` : ''}
    on:update={(event) => event.detail !== step.task && onchange(draft.changeTask(definition, step, event.detail, { options, workflows, tasks }))}>
    {#if !choices.some(({ task }) => task === step.task)}<SelectItem value={step.task} text={step.task ? `${taskText(step.task)} (not available here)` : 'Select a task'} />{/if}
    {#each choices as { task, text } (task)}<SelectItem value={task} {text} />{/each}
  </Select>
{/if}
{#if !isCopy || step.after.length}<WorkflowConditions {definition} {step} {steps} {onchange} />{/if}

{#if step.task === draft.VALIDATE}
  <Select size="sm" labelText="Rule set" selected={kindOf(ruleSet)} on:update={(event) => event.detail !== kindOf(ruleSet) && set({ parameters: { ...own.parameters, ruleSet: event.detail } })}>
    {#if ruleSet === undefined}<SelectItem value="" text="Select a rule set" />{:else if kindOf(ruleSet) === ASK}<SelectItem value={ASK} text={questionText(ruleSet)} />
    {:else if !ruleSets.some(({ name }) => name === ruleSet)}<SelectItem value={kindOf(ruleSet)} text={`${kindOf(ruleSet)} (not in this dataset)`} />{/if}
    {#each ruleSets as rule (rule.name)}<SelectItem value={rule.name} text={nameOfRule(rule)} />{/each}
  </Select>
{/if}
{#if uses('answers')}{#key step.task}<WorkflowAnswers {definition} {step} {onchange} />{/key}{/if}
{#if uses('resultAuthority')}
  {const value = $derived(own.resultAuthority)}
  <Select size="sm" labelText="Authority of the result" selected={kindOf(value)} on:update={(event) => event.detail !== kindOf(value) && (event.detail === ASK ? onchange(draft.askAtStart(definition, id, 'resultAuthority')) : set({ resultAuthority: event.detail || undefined }))}>
    <SelectItem value={ASK} text={questionText(value)} />
    <SelectItem value="" text="the only authority of the data" />
    {#each [...new Set([...authorities, ...value !== undefined && kindOf(value) !== ASK ? [kindOf(value)] : []])] as authority (authority)}<SelectItem value={authority} text={showAuthority(authority)} />{/each}
  </Select>
{/if}
{#if uses('require')}
  {const isKnown = $derived([undefined, 'ALL', 'ONE'].includes(own.require))}
  <Select size="sm" labelText="Scenario times that must have a solution" selected={isKnown ? own.require ?? 'ALL' : kindOf(own.require)} on:update={(event) => event.detail !== (own.require ?? 'ALL') && set({ require: event.detail === 'ALL' ? undefined : event.detail })}>
    {#if !isKnown}<SelectItem value={kindOf(own.require)} text={`${kindOf(own.require)} (not known)`} />{/if}
    <SelectItem value="ALL" text="All" /><SelectItem value="ONE" text="One is sufficient" />
  </Select>
{/if}
<div class="three">
  <TextInput size="sm" labelText="Attempts" value={own.attempts === undefined ? '' : `${own.attempts}`} placeholder={`usually ${options.attempts}`} inputmode="numeric"
    on:input={(event) => { const text = `${event.detail ?? ''}`.trim(); set({ attempts: !text ? undefined : /^\d{1,9}$/.test(text) ? Number(text) : text }, 'attempts') }} />
  {#if own.pause !== undefined || own.attempts > 1}<TimeField label="Pause" value={own.pause} usual={options.pause} onchange={(pause) => set({ pause }, 'pause')} />{/if}
  <TimeField label="Time limit" value={own.timeLimit} usual={options.timeLimit} onchange={(timeLimit) => set({ timeLimit }, 'limit')} />
</div>
{#if step.task !== draft.VALIDATE && parameters.form?.parameters.length}
  {#key step.task}<Parameters module={parameters.form} values={parameters.values} onchange={(next) => onchange(draft.setParameters(definition, step, parameters, next), `parameters ${id}`)} />{/key}
{/if}
{#if step.task !== draft.VALIDATE && parameters.others.length}
  <ul class="plain-list">{#each parameters.others as { name, title, input, text } (name)}<li>{title}: {input ? `ask at the start: ${input.title ?? input.name}` : text} <button type="button" class="plain" onclick={() => onchange(draft.removeParameter(definition, step, name))}>Use the usual value<span class="hidden">{' '}for {title}</span></button></li>{/each}</ul>
{/if}
<details>
  <summary>More</summary>
  {#if uses('authorities')}
    <Select size="sm" labelText="Authorities" selected={isMany ? 'these' : kindOf(own.authorities)} on:update={(event) => { const kind = isMany ? 'these' : kindOf(own.authorities); if (event.detail !== kind) { if (event.detail === ASK) onchange(draft.askAtStart(definition, id, 'authorities')); else set({ authorities: event.detail === 'these' ? authorities.slice(0, 1) : undefined }) } }}>
      <SelectItem value="" text="all" /><SelectItem value="these" text="only these" /><SelectItem value={ASK} text={questionText(own.authorities)} />
      {#if own.authorities !== undefined && !isMany && kindOf(own.authorities) !== ASK}<SelectItem value={kindOf(own.authorities)} text={`${kindOf(own.authorities)} (not known)`} />{/if}
    </Select>
    {#if isMany}<fieldset><legend class="hidden">Selected authorities</legend>{#each allAuthorities as authority (authority)}{const isChosen = $derived(own.authorities.includes(authority))}<Checkbox labelText={showAuthority(authority)} checked={isChosen} on:check={(event) => event.detail !== isChosen && set({ authorities: event.detail ? [...own.authorities, authority] : own.authorities.filter((name) => name !== authority) })} />{/each}</fieldset>{/if}
  {/if}
  {#if uses('status')}
    <TextInput size="sm" labelText="Text after a success" placeholder="successful" value={names.done ?? ''} on:input={(event) => setName('done', `${event.detail ?? ''}`)} />
    <TextInput size="sm" labelText="Text after a failure" placeholder="failed" value={names.failed ?? ''} on:input={(event) => setName('failed', `${event.detail ?? ''}`)} />
  {/if}
  {#if silent.length && !isCopy}<p class="quiet">Modules without an answer now: {silent.join(', ')}. Their tasks are not in the field "Task".</p>{/if}
  <TextInput size="sm" labelText="Short name" helperText="For programs" value={typeof own.id === 'string' ? own.id : ''} on:change={(event) => onrename(`${event.detail ?? ''}`.trim())} />
</details>
<Button size="small" kind="danger-ghost" on:click={ondelete}>Delete the step</Button>
