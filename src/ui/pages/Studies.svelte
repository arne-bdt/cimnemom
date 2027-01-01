<script>
  import { tick, untrack } from 'svelte'
  import { Button, InlineLoading, InlineNotification, Modal, RadioButton, RadioButtonGroup, TextInput } from 'carbon-components-svelte'
  import { getSession, may, readSession } from '../lib/access.js'
  import { change, download, read } from '../lib/api.js'
  import { describeFile, runSteps, save, STUDY_FORMS, studyPath } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { forNewStudy, gridText, handOver, leftOutText, takeFiles } from '../lib/studies.js'
  import { isEdit, readAuthor } from '../lib/session.js'
  import { inParallel } from '../lib/tasks.js'
  import { versionName } from '../lib/versions.js'
  import * as workflows from '../lib/workflows.js'
  import { counted } from '../lib/names.js'
  import InternalChoice from '../parts/InternalChoice.svelte'
  import Loader from '../parts/Loader.svelte'
  import NewStudy from '../parts/NewStudy.svelte'
  import Table from '../parts/Table.svelte'
  import Time from '../parts/Time.svelte'
  let { selection, data, navigate, reload, titles } = $props()

  let isOpen = $state(false)
  let task = $state('')
  let steps = $state.raw([])
  let made = $state('')
  let deleted = $state('')
  let typed = $state('')
  let exported = $state('')
  let form = $state('full')
  /** A new study starts from master data. Thus the page of a study leads to its master data. */
  const isStudy = $derived(data.session.type === 'STUDY')
  /** The files that the user selected on the page "Import and export" */
  let given = $state.raw(null)
  // A link from a different page opens the dialogue. The address then loses this part, thus a new load of the page does not open it again.
  $effect(() => {
    if (selection.mode !== 'new') return
    untrack(() => {
      given = takeFiles(forNewStudy(data.dataset))
      isOpen = !isStudy && !reason
      navigate({ mode: '' }, true)
    })
  })
  /** The button that opens the dialogue. It gets the focus again, because the dialogue disappears with its focus. */
  let opener = $state(null)
  const load = $derived.by(() => {
    const { datasets } = data
    return async () => {
      const answers = await inParallel(datasets.map((dataset) => () => read(`/${encodeURIComponent(dataset)}/study`)))
      // A study without a copy from master data has no period. Only the session tells its type.
      const without = datasets.filter((_, i) => answers[i].error)
      const sessions = await inParallel(without.map((dataset) => () => readSession(dataset)))
      const list = datasets.map((dataset, i) => {
        const session = sessions[without.indexOf(dataset)]?.value
        const isLoaded = answers[i].error?.code !== 'not_loaded'
        // Only the creator and an administrator can delete such a study.
        return { dataset, study: answers[i].value ?? null, isMasterData: session?.type === 'MASTER_DATA', origin: !isLoaded ? 'not loaded' : session?.isCopy ? 'copy not complete' : 'no copy of master data', isCreator: Boolean(session?.isCreator) }
      })
      return { studies: list.filter(({ isMasterData }) => !isMasterData).sort((a, b) => (b.study?.source === data.dataset) - (a.study?.source === data.dataset)), others: list.filter(({ isMasterData }) => isMasterData).map(({ dataset }) => dataset), origin: answers[datasets.indexOf(data.dataset)]?.value ?? null }
    }
  })
  let all = $state.raw(null)
  async function run(list) {
    made = ''
    await runSteps(list, (text, results) => { task = text; steps = [...results] })
    reload()
    return steps.every((step) => step.isDone)
  }
  const open = (dataset, more = {}) => ({ ...model.NO_DETAILS, view: 'overview', dataset, at: '', into: '', mas: [], scenarioTime: '', start: '', version: '', ...more })
  /** @param files the import of these files starts on the page of the new study. The kind is the content that the user selected for them. */
  async function make({ name, body, files, kind, source, day, workflow }, keys) {
    const before = given
    close()
    if (workflow) {
      let started
      if (await run([[`Start the workflow "${workflows.titleOf(workflow)}"`, async () => {
        started = await workflows.sendOnce(keys, body, send)
        return `The workflow makes the study ${name}.`
      }]])) navigate({ ...model.NO_DETAILS, view: 'run', run: started.id })
      return
    }
    if (!await run([[`Make the study ${name}`, async () => { await send(body); return 'The study is ready. Changes in it have no effect on the master data.' }]])) {
      // The user can correct the problem. Then nobody selects the files again.
      if (source === 'files') unused = files === before?.files ? before : { files, kind }
      return
    }
    if (source === 'files') {
      handOver(name, files, { kind })
      navigate(open(name, { view: 'files' }))
    } else if (source === 'deliveries') navigate({ ...open(name, { view: 'deliveries' }), day })
    else made = name
  }
  async function close() {
    isOpen = false
    given = null
    await tick()
    opener?.querySelector('button')?.focus()
  }
  /** The files of a study that the service did not make */
  let unused = $state.raw(null)
  function start() {
    given = unused
    unused = null
    isOpen = true
  }
  const send = (body) => change(`${data.base}/studies${body.grid ? '' : `?${new URLSearchParams(model.versionParameters(body.at))}`}`, { body: JSON.stringify({ ...body, at: undefined }), type: 'application/json', author: readAuthor() })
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
  const reason = $derived(!may('EDIT') ? 'Your role does not permit a new study.' : isEdit(selection) ? 'Save your changes first. A study needs a saved version.' : !data.entries.length ? 'This dataset contains no models.' : '')
</script>

<svelte:head><title>Studies – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Studies</h1>
<div aria-live="polite">
  {#if task}<InlineLoading description={`${task} …`} />{/if}
  {#each steps as { isDone, text, detail }}<InlineNotification kind={isDone ? 'success' : 'error'} lowContrast hideCloseButton focusOnOpen={false} title={text} subtitle={detail} />{/each}
  {#if made}<p class="row centered"><Button size="small" href={model.writeSelection(open(made, { view: 'start' }))}>Open the study {made}</Button> <a href={model.writeSelection(open(made, { view: 'calculation' }))}>Calculate with it</a></p>{/if}
</div>

{#if isStudy}
  <p>{#if all?.origin}<a href={model.writeSelection(open(all.origin.source, { view: 'studies' }))}>New study from {all.origin.source}</a>{:else}To make a new study, select master data above.{/if}</p>
{:else}
  <p class="row centered" bind:this={opener}><Button size="small" disabled={Boolean(task || reason)} on:click={start}>New study …</Button>{#if unused}<span>It uses {unused.files.length > 2 ? counted(unused.files.length, 'file') : unused.files.map((file) => file.name).join(' and ')} again.</span>{/if}{#if reason}<span class="reason" role="status">{reason}</span>{/if}</p>
  {#if isOpen}<NewStudy {selection} {data} {titles} {load} onmake={make} {given} onclose={close} />{/if}
{/if}

{#snippet remover(dataset)}<Button size="small" kind="ghost" aria-label={`Delete ${dataset}`} disabled={Boolean(task)} on:click={() => { typed = ''; deleted = dataset }}>Delete …</Button>{/snippet}

<Loader load={async (signal) => all = await load(signal)} title="The studies did not load">
  {#snippet children({ studies, others })}
    {#if studies.length}
    <Table label="Studies" columns={['Name', 'Period', 'Grid', 'Operating data', 'Action']}>
      {#each studies as { dataset, study, origin, isCreator } (dataset)}
        <tr><th scope="row"><a href={model.writeSelection(open(dataset, { view: 'start' }))}>{dataset}</a></th>
          <td>{#if study}<Time time={study.start} /> to <Time time={study.end} />{/if}</td>
          <td class="text">{#if study}{study.source}{#if gridText(study)}, {gridText(study)}{/if}{#if leftOutText(study)}{' '}<strong class="outdated" title={study.grid.leftOut.join(', ')}><span aria-hidden="true">▲</span> {leftOutText(study)}</strong>{/if} <span class="quiet">commit {study.sourceCommit.slice(-8)}{#if study.mas.length}, only {study.mas.map(model.showAuthority).join(', ')}{/if}</span>{:else}<span class="quiet">{origin}</span>{/if}</td>
          <td class="text">{#if study}{study.operatingTimes ? counted(study.operatingTimes, 'time') : 'none'}{#if study.operating}{' '}<span class="quiet">from {study.operating.study}</span>{/if}{/if}</td>
          <td><div class="actions">{#if study}<a href={model.writeSelection(open(dataset, { view: 'compare' }))}>Compare<span class="hidden">{' '}{dataset}</span></a>
              <Button size="small" kind="ghost" aria-label={`Export ${dataset}`} disabled={Boolean(task)} on:click={() => { internal = []; exported = dataset }}>Export …</Button>{/if}
            {#if may('CONFIGURE') || (study || isCreator) && may('EDIT')}{@render remover(dataset)}{/if}</div></td></tr>
      {/each}
    </Table>
    {:else}<p class="quiet">No studies</p>{/if}
    {#if others.length && may('CONFIGURE')}
      <details><summary>Master data ({others.length})</summary>
        <ul class="pages">{#each others as dataset (dataset)}<li><a href={model.writeSelection(open(dataset, { view: 'start' }))}>{dataset}</a> {@render remover(dataset)}</li>{/each}</ul></details>
    {/if}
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
