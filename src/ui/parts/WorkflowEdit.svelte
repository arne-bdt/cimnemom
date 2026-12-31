<script>
  import { Button, InlineLoading, Modal, Select, SelectItem, TextArea } from 'carbon-components-svelte'
  import { tick } from 'svelte'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { guard } from '../lib/unsaved.js'
  import * as draft from '../lib/workflowdraft.js'
  import { stepText, titleOf, TYPES } from '../lib/workflows.js'
  import Problem from './Problem.svelte'
  import Table from './Table.svelte'
  import WorkflowDiagram from './WorkflowDiagram.svelte'
  import WorkflowSettings from './WorkflowSettings.svelte'
  import WorkflowStepForm from './WorkflowStepForm.svelte'
  /**
   * The editor for one workflow. All views show the same draft, and only "Save" changes the dataset.
   * @param item  the stored workflow that the user changes, or null for a new one
   * @param from  the workflow that a new one copies, or null
   * @param facts { type, options, modules, ruleSets, authorities, workflows } from the service
   * @param onsave gets the name after the save
   */
  // The tag of the design item is in the file workflowdraft.js.
  let { base, item, from, facts, selection, onsave } = $props()
  // The page makes this part one time for each workflow. A later answer of the service must not replace the draft.
  /* svelte-ignore state_referenced_locally */
  const [old, names] = [item, facts.workflows.map(({ name }) => name)]
  // svelte-ignore state_referenced_locally
  const source = old?.definition ?? (from ? draft.copyOf(from.definition, names) : draft.newWorkflow(facts.type, names))
  // Somebody can save a text that is not JSON with a different function.
  const first = typeof source === 'string' ? draft.newHistory({}, source) : draft.newHistory(source)
  let history = $state.raw(first)
  let stamp = draft.stampOf(old)
  let isSaved = $state(false)
  let selected = $state('')
  /** A new form for each selection. A new short name or "Undo" keeps the form of the same step, and thus the focus. */
  let formNumber = $state(0)
  /** The texts that cannot be a short name. The draft keeps the old name, thus all conditions stay correct. */
  let refused = $state.raw([])
  /** The key of the place that the user selected. An empty key is the end, thus null means the usual place. */
  let place = $state(null)
  // On a small screen, the list is easier to use than the diagram.
  const TABS = matchMedia('(max-width: 42rem)').matches ? ['List', 'Diagram', 'JSON'] : ['Diagram', 'List', 'JSON']
  let tab = $state(typeof source === 'string' ? 'JSON' : TABS[0])
  let panel = $state.raw(null)
  let conflict = $state.raw(null)
  let isAsking = $state(false)
  /** The last answer of the service about a draft: { problems, error } */
  let answer = $state.raw(null)
  const task = new Task(() => {}, 'Other persons change this dataset at this moment. Try again.')

  const definition = $derived(history.now.definition)
  const steps = $derived(draft.viewOf(definition))
  const drawn = $derived(draft.forDiagram(steps))
  const step = $derived(steps.find(({ id }) => id === selected) ?? null)
  const places = $derived(draft.placesFor(steps, step?.id))
  const newPlace = $derived(places.find(({ key }) => key === place) ?? draft.usualPlace(places))
  const tasks = $derived(draft.tasksFor(facts.options, facts.modules, definition.appliesTo))
  const wrongText = $derived(history.now.text === null ? '' : draft.readText(history.now.text).problem)
  const isChanged = $derived(!draft.isSame(first.now.definition, definition) || Boolean(wrongText))
  const hasInput = $derived(isChanged && !isSaved)
  $effect(() => guard(() => hasInput))

  // The service examines each version of the draft, with the same rules as for the save.
  const PAUSE = 300
  let turn = $state(0)
  $effect(() => {
    void turn
    const [now, request] = [definition, new AbortController()]
    const timer = setTimeout(() => draft.examine(base, old?.name, now, request.signal).then((found) => { answer = { problems: draft.problemsForForm(found, now) } }, (error) => { if (!request.signal.aborted) answer = { problems: [], error } }), PAUSE)
    return () => { clearTimeout(timer); request.abort() }
  })
  /** The user possibly logged in again in a different window. */
  const examineAgain = () => { if (answer?.error) turn++ }
  const local = (text, more) => ({ step: null, text, form: text, field: text, ...more })
  const sameName = $derived(!old && names.includes(definition.name) ? [local(`This dataset already has a workflow with the short name ${definition.name}. Select a different one.`, { member: 'name' })] : [])
  const problems = $derived([...sameName, ...refused, ...(answer?.problems ?? []).filter((one) => !refused.some((other) => other.step === one.step && other.member === one.member))])
  const byStep = $derived(draft.problemsBy(problems, steps))
  /** The problems of the visible form */
  const shown = $derived(step ? byStep.get(step.id) ?? [] : problems.filter((problem) => !problem.step))
  /** A new problem makes the line at the bottom and the list higher. The field in which the user writes must stay visible. */
  $effect(() => {
    void problems.length
    if (panel?.contains(document.activeElement)) document.activeElement.scrollIntoView({ block: 'nearest' })
  })
  const counts = $derived(new Map([...byStep].map(([id, list]) => [id, list.length])))
  const reason = $derived(wrongText ? 'Correct the JSON text first.' : problems.length ? '' : old && !isChanged ? 'There are no changes.' : '')

  const isSaving = $derived(Boolean(task.text))
  const isVisible = (element) => element.checkVisibility()
  /** If a change removes the element with the focus, the focus goes to the next one of the form, and not to the start of the page. */
  function keepFocus() {
    const all = () => [...panel?.querySelectorAll('input, select, button, summary') ?? []].filter(isVisible)
    const active = document.activeElement
    const place = all().indexOf(active)
    if (place >= 0) tick().then(() => { if (!active.isConnected || active.disabled) all().slice(0, place + 1).at(-1)?.focus() })
  }
  function put(next, group = '') {
    keepFocus()
    told = ''
    history = draft.record(history, { definition: next, text: null }, group)
  }
  function write(text) {
    const { definition: next } = draft.readText(text)
    refused = []
    history = draft.record(history, { definition: next ?? definition, text: next && text === draft.jsonOf(next) ? null : text }, 'json')
  }
  /** The buttons and the keys for "Undo" and "Redo" */
  async function move(isUndo) {
    const count = (isUndo ? history.past : history.future).length - 1
    if (count < 0 || isSaving) return
    const active = document.activeElement
    const [place, number] = [steps.indexOf(step), steps.length]
    refused = []
    history = (isUndo ? draft.undo : draft.redo)(history)
    // The step possibly has its other short name now.
    if (place >= 0 && !step && steps.length === number) selected = steps[place].id
    told = isUndo ? `Undone. You can undo ${counted(count, 'more change')}.` : `Redone. You can redo ${counted(count, 'more change')}.`
    await tick()
    if (!active.isConnected || active.disabled) document.querySelector('.workflow-tabs .bx--btn:not(:disabled)')?.focus()
  }
  async function focusForm(isNew = false) {
    await tick()
    const field = panel?.querySelector('[data-first] input')
    field?.focus()
    if (isNew) field?.select()
  }
  function select(id, byKey = false) {
    if (id !== selected) { formNumber++; refused = [] }
    selected = id
    place = null
    if (byKey) focusForm()
  }
  const focusButtons = () => document.querySelector('#add-steps button')?.focus()
  function insert(after, before) {
    // The text with the error must not disappear.
    if (wrongText) return
    if (after !== selected) select(after)
    place = draft.keyOfPlace(after, before)
    focusButtons()
  }
  function add(chosen) {
    const made = draft.addStep(definition, newPlace, draft.stepFor(chosen, steps.map(({ title }) => title), facts))
    put(draft.withQuestion(made.definition, made.id, facts.options))
    select(made.id)
    focusForm(true)
  }
  /** The usual place for a new step is after the selected one. */
  function addAfter() {
    place = null
    focusButtons()
  }
  async function changeType(appliesTo) {
    put({ ...definition, appliesTo })
    await tick()
    focusButtons()
  }
  function remove() {
    const { title, after } = step
    put(draft.removeStep(definition, step.id))
    select(after[0]?.step ?? '')
    told = `${title} is deleted. "Undo" brings it back.`
    focusForm()
  }
  /** @param reason why the text cannot be the name. Without a reason, the member and all values in it have no refused text any more. */
  function refuse(member, value = '', reason = '') {
    refused = refused.filter((item) => item.member !== member && !item.member.startsWith(`${member}/`))
    if (reason) refused = [...refused, local(reason, { step: step.id, member, value, isRefused: true })]
  }
  function rename(name) {
    const reason = name === step.own.id ? '' : draft.reasonAgainstStepName(steps, step.id, name)
    refuse('id', name, reason)
    if (reason || name === step.own.id) return
    const place = steps.indexOf(step)
    put(draft.renameStep(definition, step.id, name))
    selected = steps[place].id
    refused = refused.map((item) => ({ ...item, step: selected }))
  }
  /** A new workflow gets its short name from the title, until the user enters a different one. */
  function setTitle(title) {
    const isUsual = !old && definition.name === draft.freeName(`${definition.title ?? ''}`, names, 'workflow')
    put({ ...definition, title, ...isUsual && { name: draft.freeName(title, names, 'workflow') } }, 'title')
  }
  let told = $state('')
  /** Checks and calculations are not possible in master data. The service tells this with the types of its tasks. */
  const otherType = $derived(draft.typeWithMore(facts.options, definition.appliesTo))
  const show = (id) => { if (tab === 'JSON' && !wrongText) tab = TABS[0]; select(id, true) }

  async function save() {
    const hadFocus = document.activeElement?.closest('.save-bar, .bx--modal')
    await task.run('Save the workflow', store)
    await tick()
    // The button was not active during the save, thus it lost the focus.
    if (!isSaved && !isAsking && hadFocus) focusSave()
  }
  const focusSave = () => document.querySelector('.save-bar button')?.focus()
  async function store() {
    const [now, name] = [definition, old?.name ?? definition.name]
    const result = await draft.saveDraft(base, name, now, stamp, readAuthor())
    if (result.problems) answer = { problems: draft.problemsForForm(result.problems, now) }
    else if (result.conflict) { conflict = result.conflict; isAsking = true }
    else { isSaved = true; onsave(name) }
  }
  function replace() {
    isAsking = false
    stamp = conflict.isDeleted ? '' : draft.stampOf(conflict)
    save()
  }
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'workflows', ...change })
  const isText = (node) => Boolean(node.closest?.('input, textarea, select'))
  function onkeydown(event) {
    if (!(event.ctrlKey || event.metaKey) || event.altKey || isText(event.target)) return
    const key = event.key.toLowerCase()
    if (key === 'z' || key === 'y') { event.preventDefault(); move(key !== 'y' && !event.shiftKey) }
  }
  /** Back to the box or the row of the step, thus the keyboard does not start again at the top. */
  const leaveForm = (event) => { if (event.key === 'Escape' && step) document.querySelector('.workflow-view [aria-pressed="true"]')?.focus() }
  function turnTab(event) {
    const by = { ArrowRight: 1, ArrowLeft: -1 }[event.key]
    if (!by) return
    event.preventDefault()
    tab = TABS[(TABS.indexOf(tab) + by + TABS.length) % TABS.length]
    tick().then(() => document.getElementById(`tab-${tab}`)?.focus())
  }
  if (!old && !from) focusForm(true)
</script>

<svelte:window onbeforeunload={(event) => { if (hasInput) event.preventDefault() }} {onkeydown} onfocus={examineAgain} />

<!-- During a save, the draft must not change. Otherwise the last input would be lost after the save. -->
<div inert={isSaving}>
<div class="workflow-head"><h1>{old ? 'Edit' : 'New'}: {typeof definition.title === 'string' && definition.title || definition.name || 'workflow'}</h1>
  <div class="workflow-tabs">
    <Button size="small" kind="ghost" disabled={!history.past.length} on:click={() => move(true)}>Undo</Button>
    <Button size="small" kind="ghost" disabled={!history.future.length} on:click={() => move(false)}>Redo</Button>
    <div role="tablist" tabindex="-1" aria-label="Views of the workflow" onkeydown={turnTab}>
      {#each TABS as name (name)}<button type="button" role="tab" id={`tab-${name}`} aria-selected={tab === name} aria-controls="workflow-view" tabindex={tab === name ? 0 : -1} onclick={() => { tab = name }}>{name}{#if name === 'JSON' && wrongText}<span class="missing">{' '}✖<span class="hidden"> with an error</span></span>{/if}</button>{/each}
    </div>
  </div>
</div>
{#if old?.isSupplied}<p class="quiet">Your change makes an own version for this dataset. The supplied workflow stays.</p>{/if}
{#if !wrongText && tab !== 'JSON'}
  <div class="add-steps" id="add-steps" role="group" aria-label="Add a step">
    <span aria-hidden="true">Add a step</span>
    {#if steps.length}<Select size="sm" hideLabel labelText="Place" selected={newPlace.key} on:update={(event) => { place = event.detail }}>{#each places as { key, text } (key)}<SelectItem value={key} {text} />{/each}</Select>{/if}
    {#each draft.buttonsFor(tasks) as chosen (chosen.name)}<Button size="small" kind="tertiary" on:click={() => add(chosen)}>+ {chosen.name}</Button>{/each}
    {#if otherType}<p class="quiet">Checks and calculations are only for {TYPES[otherType].text}. <button type="button" class="plain" onclick={() => changeType(otherType)}>Make the workflow for {TYPES[otherType].text}</button></p>{/if}
  </div>
{/if}
<div class={['workflow-editor', tab === 'JSON' && 'is-text']}>
  <div class="workflow-view" id="workflow-view" role="tabpanel" aria-labelledby={`tab-${tab}`}>
    {#if tab === 'JSON'}
      <TextArea rows={28} hideLabel labelText="Definition as JSON" spellcheck="false" value={history.now.text ?? draft.jsonOf(definition)} invalid={Boolean(wrongText)} invalidText={wrongText} on:input={(event) => write(event.target.value)} />
    {:else if !steps.length}<p class="empty">No steps. Add the first one above.</p>
    {:else if tab === 'Diagram'}
      <WorkflowDiagram steps={drawn} editor={{ selected: step?.id ?? '', place: newPlace.key, counts, onselect: select, oninsert: insert,
        onconnect: (before, after) => { put(draft.addCondition(definition, after, before)); select(after) }, canConnect: (before, after) => !wrongText && !draft.reasonAgainstWay(steps, before, after) }} />
    {:else}
      <Table label="Steps" columns={['Step', 'Task', 'After']}>
        {#each draft.rowsOf(steps) as row (row.id)}
          <tr class={[row.id === step?.id && 'chosen']}><th scope="row"><button type="button" class="plain" aria-pressed={row.id === step?.id} onclick={(event) => select(row.id, event.detail === 0)}>{row.title}</button>{#if counts.get(row.id)}<div class="missing">✖ {counted(counts.get(row.id), 'problem')}</div>{/if}</th><td>{row.task}</td><td class="text wide">{row.after}</td></tr>
        {/each}
      </Table>
    {/if}
  </div>
  {#if wrongText && tab !== 'JSON'}
    <section class="workflow-form" aria-label="Error in the JSON text">
      <p><strong class="missing">The JSON text has an error.</strong> You see the last correct version.</p>
      <div class="row"><Button size="small" on:click={() => { tab = 'JSON'; tick().then(() => document.querySelector('.workflow-view textarea')?.focus()) }}>Correct the text</Button><Button size="small" kind="tertiary" on:click={() => { put(definition); focusForm() }}>Discard the text</Button></div>
    </section>
  {:else if tab !== 'JSON'}
    <!-- svelte-ignore a11y_no_noninteractive_element_interactions (the key "Escape" goes back to the step) -->
    <section class="workflow-form" aria-label={step ? `Step ${step.title}` : 'Settings of the workflow'} bind:this={panel} onkeydown={leaveForm}>
      {#if step}<p><button type="button" class="plain" onclick={() => select('', true)}>Settings of the workflow</button></p>{/if}
      <h2>{step ? step.title : 'Settings of the workflow'}</h2>
      {#each step ? shown.filter(({ member }) => !draft.hasField(step, member)) : [] as { form }, index (index)}<p class="missing">✖ {form}</p>{/each}
      {#if step}{#key formNumber}<WorkflowStepForm {definition} {step} {steps} {tasks} {facts} problems={shown} onchange={put} onrename={rename} onrefuse={refuse} onadd={addAfter} ondelete={remove} />{/key}
      {:else}<WorkflowSettings {definition} options={facts.options} canRename={!old} problems={shown} ontitle={setTitle} onchange={put} />{/if}
    </section>
  {/if}
</div>
</div>

{#if task.problem}<Problem error={task.problem} />{/if}
<div class="save-bar" role="region" aria-label="Save the workflow">
  <Button size="small" disabled={Boolean(task.text || reason || problems.length)} on:click={save}>Save</Button>
  <!-- The application asks before it leaves a page with changes. -->
  <Button size="small" kind="secondary" href={link({ group: old?.name ?? from?.name ?? '' })}>Discard</Button>
  <span role="status">{#if task.text}<InlineLoading description="Save …" />{:else if wrongText || reason}{reason}{:else if problems.length}<strong class="missing">✖ {counted(problems.length, 'problem')}</strong>
    {:else if answer?.error?.code === 'login'}<span class="outdated">⚠ Your session ended. <a href={`./${link({ group: '' })}`} target="_blank" rel="noreferrer">Log in in a new window</a>, and then save. Your draft stays here.</span>
    {:else if answer?.error}<span class="outdated">⚠ The service did not examine the workflow: {answer.error.message}</span>{:else if answer}<span class="good">✔ No problems</span>{/if}</span>
  {#if old?.access?.isApproved && isChanged}<span class="quiet">After the save, an administrator must approve this version.</span>{/if}
  {#if problems.length && !wrongText}
    <ul class="problem-list">{#each problems as { step: name, text, form }, index (index)}<li>{#if steps.some(({ id }) => id === name)}<button type="button" class="plain" onclick={() => show(name)}>{steps.find(({ id }) => id === name).title}</button>{': '}{:else if name}{stepText(name, definition)}{': '}{/if}{tab === 'JSON' ? text : form}</li>{/each}</ul>
  {/if}
</div>
<span class="hidden" role="status">{told}</span>

<Modal size="sm" bind:open={isAsking} modalHeading={conflict?.isDeleted ? 'A different person deleted this workflow' : 'A different person changed this workflow'} primaryButtonText={conflict?.isDeleted ? 'Save my draft' : 'Replace the other version'} secondaryButtonText="Back to my draft"
  selectorPrimaryFocus=".bx--btn--secondary" on:click:button--secondary={() => { isAsking = false }} on:close={() => { isAsking = false; tick().then(focusSave) }} on:submit={replace}>
  <p>Your draft is not saved, and nothing is lost.</p>
  {#if conflict && !conflict.isDeleted}<p><a href={`./${link({ group: conflict.name })}`} target="_blank" rel="noreferrer">Show the other version of "{titleOf(conflict)}" in a new window</a></p>
    <p>If you replace it, only the history keeps the other version.</p>{/if}
</Modal>
