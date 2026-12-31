<script>
  import { Button, Checkbox, InlineLoading, InlineNotification, Modal, RadioButton, RadioButtonGroup, Select, SelectItem, TextInput } from 'carbon-components-svelte'
  import { getSession, may, readSession } from '../lib/access.js'
  import { change, download, read } from '../lib/api.js'
  import { describeFile, runSteps, save, STUDY_FORMS, studyPath } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { defaultPeriod, problemOf, requestOf, toLocal, toUtc } from '../lib/studies.js'
  import { isEdit, readAuthor } from '../lib/session.js'
  import { inParallel } from '../lib/tasks.js'
  import { scenarioTimes } from '../lib/times.js'
  import { versionName } from '../lib/versions.js'
  import * as workflows from '../lib/workflows.js'
  import InternalChoice from '../parts/InternalChoice.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  import WorkflowInputs from '../parts/WorkflowInputs.svelte'
  let { selection, data, navigate, reload, titles } = $props()

  let name = $state('')
  let mas = $state.raw([])
  let omit = $state.raw([])
  let period = $state.raw(null)
  let task = $state('')
  let steps = $state.raw([])
  let made = $state('')
  let deleted = $state('')
  let typed = $state('')
  let exported = $state('')
  let form = $state('full')
  const authorities = $derived([...new Set(data.entries.filter((entry) => entry.kind === 'grid').map((entry) => entry.data.mas).filter(Boolean))].sort())
  const profiles = $derived([...new Set(data.entries.filter((entry) => entry.kind === 'grid').map((entry) => entry.data.profile))].sort())
  const times = $derived(period ?? defaultPeriod(scenarioTimes(data.entries)))
  const input = $derived({ name: name.trim(), ...times, mas, omit })

  // [impl->dsn~ui-study-workflow~2]
  /** The workflows that can continue after the copy */
  let offered = $state.raw([])
  let offerProblem = $state.raw(null)
  /** The name of a workflow, or an empty text for "Nothing". Null: the user selected nothing, and the page proposes one. */
  let selected = $state.raw(null)
  let edited = $state.raw({})
  /** The form shows only after the content above and in it. If the button moves during a click, the browser ignores the click. */
  let hasList = $state(false)
  let hasOffers = $state(false)
  const keys = workflows.makeKeys()
  $effect(() => {
    const [{ base }, request] = [data, new AbortController()]
    workflows.readWorkflows(base, request.signal).then((answer) => { offered = workflows.forNewStudy(answer); offerProblem = null }, (error) => { if (!request.signal.aborted) { offered = []; offerProblem = error } })
      .finally(() => { if (!request.signal.aborted) hasOffers = true })
    return () => request.abort()
  })
  const usual = $derived(workflows.usualForNewStudy(offered))
  /** Without a selection of the user, a new study must also be possible if the usual workflow cannot start. */
  const reasonAgainstUsual = $derived(usual ? workflows.reasonAgainstStudy(usual) : '')
  const workflow = $derived(selected === null ? reasonAgainstUsual ? null : usual : offered.find(({ name }) => name === selected) ?? null)
  const owners = $derived(mas.length ? mas : authorities)
  const values = $derived(workflow && (edited[workflow.name] ?? workflows.firstValues(workflow, owners)))
  const problem = $derived(problemOf(input, data.datasets) || (workflow ? workflows.reasonAgainstStudy(workflow) || workflows.missingInputs(workflow, values) : ''))

  const load = $derived.by(() => {
    const { datasets } = data
    return async () => {
      const answers = await inParallel(datasets.map((dataset) => () => read(`/${encodeURIComponent(dataset)}/study`))).finally(() => { hasList = true })
      // A study without a copy from master data has no period. Only the session tells its type.
      const without = datasets.filter((_, i) => answers[i].error?.code === 'not_found')
      const sessions = await inParallel(without.map((dataset) => () => readSession(dataset)))
      return datasets.map((dataset, i) => {
        const session = sessions[without.indexOf(dataset)]?.value
        // Only the creator and an administrator can delete such a study.
        const origin = session?.type !== 'STUDY' ? 'not a study' : session.isCopy ? 'copy not complete' : 'no copy of master data'
        return { dataset, study: answers[i].value ?? null, isLoaded: answers[i].error?.code !== 'not_loaded', origin, isCreator: Boolean(session?.isCreator) }
      })
    }
  })
  async function run(list) {
    made = ''
    await runSteps(list, (text, results) => { task = text; steps = [...results] })
    reload()
    return steps.every((step) => step.isDone)
  }
  const open = (dataset, more = {}) => ({ ...model.NO_DETAILS, view: 'overview', dataset, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '', ...more })
  async function make(event) {
    event.preventDefault()
    if (problem) return
    const version = new URLSearchParams(model.versionParameters(selection.at))
    if (workflow) {
      let started
      const request = { ...requestOf(input), workflow: workflow.name, inputs: workflows.inputValues(workflow, values) }
      if (await run([[`Start the workflow "${workflows.titleOf(workflow)}"`, async () => {
        started = await workflows.sendOnce(keys, request, (body) => change(`${data.base}/studies?${version}`, { body: JSON.stringify(body), type: 'application/json', author: readAuthor() }))
        return `The workflow makes the study ${input.name}.`
      }]])) navigate({ ...model.NO_DETAILS, view: 'run', run: started.id })
      return
    }
    if (await run([[`Make the study ${input.name}`, async () => {
      await change(`${data.base}/studies?${version}`, { body: JSON.stringify(requestOf(input)), type: 'application/json', author: readAuthor() })
      return 'The study is ready. Changes in it have no effect on its source.'
    }]])) {
      made = input.name
      name = ''
    }
  }
  const remove = async (dataset) => {
    deleted = ''
    if (await run([[`Delete ${dataset}`, async () => { await change(`/datasets/${encodeURIComponent(dataset)}`, { method: 'DELETE', author: readAuthor() }); return 'The dataset and all of its versions do not exist now.' }]])
      && dataset === data.dataset) navigate(open('', { view: 'studies' }))
  }
  /** The page does not know the profiles of the study. Thus it shows all internal profiles that the operator selected. */
  let internal = $state.raw([])
  const exportStudy = (dataset) => {
    const chosen = internal
    exported = ''
    const version = dataset === data.dataset ? model.versionParameters(selection.at) : {}
    return run([[`Export ${dataset}`, async () => {
      const file = await download(studyPath(dataset, version, form, chosen))
      save(file.name, file.content)
      return describeFile(file)
    }]])
  }
  const toggle = (list, item, isSelected) => isSelected ? [...new Set([...list, item])] : list.filter((other) => other !== item)
</script>

<svelte:head><title>Studies – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Studies</h1>
<div aria-live="polite">
  {#if task}<InlineLoading description={`${task} …`} />{/if}
  {#each steps as { isDone, text, detail }}<InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />{/each}
  {#if made}<p class="row centered"><Button size="small" href={model.writeSelection(open(made))}>Open the study {made}</Button> <a href={model.writeSelection(open(made, { view: 'calculation' }))}>Calculate with it</a></p>{/if}
</div>

<Loader {load} title="The studies did not load">
  {#snippet children(list)}
    <Table label="Datasets" columns={['Name', 'Made from', 'Period', 'Authorities', 'Action']}>
      {#each list as { dataset, study, isLoaded, origin, isCreator } (dataset)}
        <tr><th scope="row"><a href={model.writeSelection(open(dataset))}>{dataset}</a></th>
          <td>{#if study}{study.source}, commit {study.sourceCommit.slice(-8)}{:else if !isLoaded}<span class="quiet">not loaded</span>{:else}<span class="quiet">{origin}</span>{/if}</td>
          <td>{#if study}<Time time={study.start} /> to <Time time={study.end} />{/if}</td>
          <td class="text">{study ? study.mas.map(model.showAuthority).join(', ') || 'all' : ''}</td>
          <td>{#if study}<a href={model.writeSelection(open(dataset, { view: 'compare' }))}>Compare {dataset}</a>
              <Button size="small" kind="ghost" aria-label={`Export ${dataset}`} disabled={Boolean(task)} on:click={() => { internal = []; exported = dataset }}>Export …</Button>{/if}
            {#if may('CONFIGURE') || (study || isCreator) && may('EDIT')}<Button size="small" kind="ghost" aria-label={`Delete ${dataset}`} disabled={Boolean(task)} on:click={() => { typed = ''; deleted = dataset }}>Delete …</Button>{/if}</td></tr>
      {/each}
    </Table>
  {/snippet}
</Loader>

<Modal size="sm" open={Boolean(exported)} modalHeading={`Export ${exported}`} primaryButtonText="Export the study" secondaryButtonText="Cancel"
  on:click:button--secondary={() => { exported = '' }} on:close={() => { exported = '' }} on:submit={() => exported && exportStudy(exported)}>
  <p>The archive contains the CIMXML models of all times{exported === data.dataset ? `, from the version "${versionName(selection.at || 'branch=main', titles)}"` : ', from the branch main'}. Results that do not agree with their inputs are not in it.</p>
  <RadioButtonGroup class="explained" orientation="vertical" legendText="Form of the models" bind:selected={form}>
    {#each STUDY_FORMS as [key, name, text] (key)}
      <RadioButton value={key}><svelte:fragment slot="labelChildren">{name} <span class="bx--form__helper-text">{text}</span></svelte:fragment></RadioButton>
    {/each}
  </RadioButtonGroup>
  {#if form !== 'full'}<p>The models of the later times get new identifiers.</p>{/if}
  <InternalChoice profiles={getSession().internalProfiles} bind:chosen={internal} />
</Modal>

<Modal danger size="sm" open={Boolean(deleted)} modalHeading={`Delete ${deleted}?`} primaryButtonText="Delete the dataset" secondaryButtonText="Keep it" primaryButtonDisabled={typed !== deleted}
  on:click:button--secondary={() => { deleted = '' }} on:close={() => { deleted = '' }} on:submit={() => typed === deleted && remove(deleted)}>
  <p>This deletes the dataset with all versions and branches. You cannot undo it.</p>
  <TextInput labelText={`Enter the name ${deleted}`} bind:value={typed} />
</Modal>

<section>
  <h2>New study from {data.dataset}</h2>
  {#if !may('EDIT')}
    <p>Your role does not permit this.</p>
  {:else if isEdit(selection)}
    <p>Save your changes first. A study needs a saved version.</p>
  {:else if !data.entries.length}
    <p>This dataset contains no models.</p>
  {:else if !hasList || !hasOffers}
    <InlineLoading description="Loading …" />
  {:else}
    <p>A study is a separate copy of the data for a period. It contains the version "{versionName(selection.at || 'branch=main', titles)}".</p>
    <form class="context" onsubmit={make}>
      <TextInput size="sm" labelText="Name of the study" bind:value={name} />
      {#each [['start', 'Start'], ['end', 'End (not included)']] as [key, label] (key)}
        <div class="bx--form-item"><label class="bx--label" for={`period-${key}`}>{label}</label>
          <input class="bx--text-input bx--text-input--sm" id={`period-${key}`} type="datetime-local" value={toLocal(times[key])} onchange={(event) => { period = { ...times, [key]: toUtc(event.currentTarget.value) } }} />
          <div class="bx--form__helper-text">{times[key] ? model.showTime(times[key]) : ''}</div></div>
      {/each}
      <fieldset><legend class="bx--label">Authorities (none selected means all)</legend>
        <div class="choices">{#each authorities as item (item)}<Checkbox labelText={model.showAuthority(item)} checked={mas.includes(item)} on:check={(event) => { if (event.detail !== mas.includes(item)) mas = toggle(mas, item, event.detail) }} />{/each}</div></fieldset>
      <fieldset><legend class="bx--label">Profiles that the study does not get</legend>
        <div class="choices">{#each profiles as item (item)}<Checkbox labelText={item} checked={omit.includes(item)} on:check={(event) => { if (event.detail !== omit.includes(item)) omit = toggle(omit, item, event.detail) }} />{/each}</div></fieldset>
      {#if offerProblem}<fieldset><Problem error={offerProblem} title="The workflows did not load" /></fieldset>{/if}
      {#if offered.length}
        <fieldset class="parameters"><legend class="bx--label">Workflow</legend>
          <div class="fields">
            <Select size="sm" labelText="After the copy" helperText={workflow ? workflows.stepsOf(workflow).slice(1).map(({ title }) => title).join(', ') : ''} selected={workflow?.name ?? ''} on:update={(event) => { selected = event.detail }}>
              <SelectItem value="" text="Nothing" />
              {#each offered as item (item.name)}<SelectItem value={item.name} text={workflows.titleOf(item)} />{/each}
            </Select>
            {#if selected === null && reasonAgainstUsual}<p class="reason" role="status">The workflow "{workflows.titleOf(usual)}" cannot start now. {reasonAgainstUsual.replace('The workflow cannot start. ', '')}</p>{/if}
            {#if workflow}<WorkflowInputs item={workflow} {values} authorities={owners} onchange={(next) => { edited = { ...edited, [workflow.name]: next } }} />{/if}
          </div></fieldset>
      {/if}
      <Button type="submit" size="small" disabled={Boolean(task) || Boolean(problem)}>Make the study</Button>
      {#if problem}<span class={name ? 'missing' : 'reason'} role="status">{problem}</span>{/if}
    </form>
  {/if}
</section>
