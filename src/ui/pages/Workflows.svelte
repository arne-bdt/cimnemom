<script>
  import { Button, InlineLoading, InlineNotification, Modal, Select, SelectItem } from 'carbon-components-svelte'
  import * as access from '../lib/access.js'
  import { may } from '../lib/access.js'
  import { save } from '../lib/files.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { branchOf, readAuthor } from '../lib/session.js'
  import { Task } from '../lib/task.svelte.js'
  import { versionName } from '../lib/versions.js'
  import * as workflows from '../lib/workflows.js'
  import FilePicker from '../parts/FilePicker.svelte'
  import Loader from '../parts/Loader.svelte'
  import PageParts from '../parts/PageParts.svelte'
  import Problem from '../parts/Problem.svelte'
  import Table from '../parts/Table.svelte'
  import WorkflowDiagram from '../parts/WorkflowDiagram.svelte'
  import WorkflowInputs from '../parts/WorkflowInputs.svelte'
  let { selection, data, navigate, reload, titles } = $props()
  // The tag of the design item is in the file workflows.js.
  const keys = workflows.makeKeys()
  const task = new Task(() => { turn++ }, 'The data changed. Try again.')
  let turn = $state(0)
  let edited = $state.raw(null)
  /** The inputs of a run that the user wants to correct */
  const proposal = workflows.takeProposal()
  const oldInputs = ({ name }) => proposal?.workflow === name && proposal.dataset === data.dataset ? proposal.inputs : {}
  let branch = $state('')
  /** What happened to each file: { file, name, title, problems } */
  let results = $state.raw([])
  /** The files that replace a workflow, until the user agrees */
  let waiting = $state.raw([])
  /** The names of the workflows whose present definition has an approval */
  let approved = $state.raw([])
  /** The names of the workflows that are a part of the installation */
  let supplied = $state.raw([])
  let deleting = $state.raw(null)
  let isDeleting = $state(false)
  /** The list for the other type of data is open. After the user added such a workflow, it opens. */
  let hasOthers = $state(false)
  const load = $derived.by(() => {
    void turn
    const { base } = data
    return (signal) => workflows.readWorkflows(base, signal)
  })
  const link = (change) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'workflows', ...change })
  const authorities = $derived([...new Set(data.entries.filter((entry) => entry.kind === 'grid').map((entry) => entry.data.mas).filter(Boolean))].sort())
  const branches = $derived(data.refs.filter((ref) => ref.type === 'branch' && ref.loaded !== false && !ref.name.startsWith('temporary-')).map((ref) => ref.name))
  /** The branch that the user sees, without the unsaved changes. */
  const target = $derived(branch || (branchOf(selection) ?? (selection.into || 'main')))

  const start = (item, values) => task.run('Start the workflow', async () => {
    const run = await workflows.sendOnce(keys, { workflow: item.name, branch: target, inputs: workflows.inputValues(item, values) }, (request) => workflows.startRun(data.base, request))
    navigate({ ...model.NO_DETAILS, view: 'run', run: run.id })
  })
  async function choose(files, { workflows: present, type }) {
    results = []
    const read = await Promise.all(files.map(async (file) => ({ file: file.name, ...workflows.readDefinition(await file.text()) })))
    const isPresent = ({ name }) => present.some((item) => item.name === name)
    const correct = read.filter(({ problems }) => !problems.length)
    results = read.filter(({ problems }) => problems.length)
    waiting = correct.filter(isPresent)
    approved = present.filter((item) => item.access?.isApproved).map(({ name }) => name)
    supplied = present.filter(({ isSupplied }) => isSupplied).map(({ name }) => name)
    const next = correct.filter((item) => !isPresent(item))
    if (next.some(({ definition }) => definition.appliesTo !== type)) hasOthers = true
    if (next.length) await add(next)
  }
  const add = (list) => task.run('Save the definition', async () => {
    try {
      for (const item of list) results = [...results, { ...item, problems: await workflows.saveWorkflow(data.base, item, readAuthor()) }]
    } finally {
      turn++
      // The new commit is a part of the version that the page shows.
      reload()
    }
  })
  const remove = (item) => task.run('Delete the workflow', async () => {
    await workflows.deleteWorkflow(data.base, item.name, readAuthor())
    results = []
    navigate({ ...model.NO_DETAILS, view: 'workflows' })
    turn++
    reload()
  })
  const approve = (item) => task.run('Approve the definition', async () => {
    try {
      await workflows.approveWorkflow(data.base, item)
    } finally { turn++ }
  })
  const all = (value) => value === '*' ? 'all' : value
  const operations = (grant) => access.OPERATIONS.filter(([id]) => grant.operations.includes(id)).map(([, text]) => text.toLowerCase()).join(', ')
  const keep = (item) => save(`${item.name}.json`, `${typeof item.definition === 'string' ? item.definition : JSON.stringify(item.definition, null, 2)}\n`, 'application/json')
  const saved = $derived(results.filter(({ problems }) => !problems.length))
  const wrong = $derived(results.filter(({ problems }) => problems.length))
</script>

<svelte:head><title>Workflows – {selection.dataset} – cimnemom</title></svelte:head>

{#snippet problemTable(label, list)}
  <Table {label} columns={[...list.length > 1 ? ['File'] : [], 'Step', 'Problem']}>
    {#each list as { file, definition, problems }, number (number)}{#each problems as { step, text }, line (line)}
      <tr>{#if list.length > 1}<th scope="row">{file}</th><td>{workflows.stepText(step, definition)}</td>{:else}<th scope="row">{workflows.stepText(step, definition)}</th>{/if}<td class="text wide">{text}</td></tr>
    {/each}{/each}
  </Table>
{/snippet}
{#snippet list(label, items, type)}
  <Table {label} columns={['Workflow', 'Steps', 'Start', 'Short name']}>
    {#each items as item (item.name)}
      <tr><th scope="row"><a href={link({ group: item.name })}>{workflows.titleOf(item)}</a>{#if item.isSupplied} <span class="mark quiet">Supplied</span>{/if}</th>
        <td class="text wide">{#if item.problems?.length}<span class="missing">{item.isSupplied ? 'It cannot start with the present configuration' : `${counted(item.problems.length, 'error')} in the definition`}</span>{:else}{workflows.stepsOf(item).map(({ title }) => title).join(', ')}{/if}</td>
        <td class="text">{item.problems?.length ? '' : type === item.definition.appliesTo ? workflows.startText(item) : 'not in this dataset'}</td><td><code>{item.name}</code></td></tr>
    {/each}
  </Table>
{/snippet}

{#snippet rights(item)}
  {const { access: own } = $derived(item)}
  {const missing = $derived(workflows.missingFor(item))}
  <section>
    <h2>Permissions of the workflow</h2>
    <p>A run uses only these permissions, and not those of the person who starts it.</p>
    {#if own.permissions.length}
      <Table label="Permissions of the workflow" columns={['Dataset', 'Authority', 'Profile', 'Operations']}>
        {#each own.permissions as grant, number (number)}<tr><td class="text">{all(grant.dataset)}</td><td class="text">{grant.mas === '*' ? 'all' : model.showAuthority(grant.mas)}</td><td>{all(grant.profile)}</td><td class="text">{operations(grant)}</td></tr>{/each}
      </Table>
    {:else if !own.hasMore}<p role="status">This workflow has no permissions.</p>{/if}
    {#if own.hasMore}<p>The workflow has more permissions, for data that you cannot read.</p>{/if}
    {#if missing.length}
      <Table label="Missing permissions" columns={['Step', 'Missing', 'Necessary']}>
        {#each missing as { step, text, isNecessary }, number (number)}<tr><th scope="row">{step ? workflows.stepText(step, item.definition) : 'All steps'}</th><td class="text wide">{text}</td><td>{isNecessary ? 'yes' : 'only for some grids'}</td></tr>{/each}
      </Table>
    {/if}
    <p role="status">{own.isApproved ? 'An administrator approved this version of the definition.' : 'No administrator approved this version of the definition. Each change of a definition needs a new approval.'}</p>
    {#if may('GRANT')}
      <div class="row">
        {#if !own.isApproved}<Button size="small" disabled={Boolean(task.text) || !own.permissions.length} on:click={() => approve(item)}>Approve this definition</Button>
          {#if !own.permissions.length}<span class="reason">Add the permissions first.</span>{/if}{/if}
        <a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'permissions', group: item.name })}>Add a permission for this workflow</a>
      </div>
    {/if}
  </section>
{/snippet}

<Loader {load} title="The workflows did not load">
  {#snippet children(answer)}
    {const { type } = $derived(answer)}
    {const split = $derived(workflows.splitWorkflows(answer))}
    {const item = $derived(selection.group ? answer.workflows.find(({ name }) => name === selection.group) : null)}
    {#if selection.group}
      <p><a href={link({})}>All workflows</a></p>
      <h1>{item ? workflows.titleOf(item) : 'Workflow'}</h1>
      {#if task.problem}<Problem error={task.problem} />{/if}
      {#if !item}
        <p role="status">This dataset has no workflow with the name {selection.group}.</p>
      {:else}
        {const reason = $derived(workflows.reasonAgainstStart(item, type))}
        {const heading = $derived(item.isSupplied ? 'Why the workflow cannot start' : 'Errors in the definition')}
        {#if item.isSupplied}<p>This workflow is a part of the installation, and each dataset shows it.</p>{/if}
        {#if item.problems?.length}
          <h2>{heading}</h2>
          {@render problemTable(heading, [item])}
        {:else}
          {const steps = $derived(workflows.stepsOf(item))}
          <h2>Diagram</h2>
          {#key item.name}<WorkflowDiagram {steps} targetOf={(step) => ({ href: `#${workflows.rowOf(step)}`, text: 'Go to the row in the table' })} onjump={workflows.showRow} />{/key}
          <h2>Steps</h2>
          <Table label="Steps" columns={['Step', 'Task', 'After', 'Settings']}>
            {#each steps as step (step.id)}
              <tr id={workflows.rowOf(step)} tabindex="-1"><th scope="row">{step.title}</th><td>{workflows.taskText(step.task)}</td><td class="text">{workflows.afterText(step, steps) || 'the start'}</td>
                <td class="text wide">{#each workflows.settingsOf(step, workflows.inputsOf(item)) as [name, value] (name)}<div>{name}: {value}</div>{/each}{#if workflows.endText(step, steps)}<div>{workflows.endText(step, steps)}</div>{/if}</td></tr>
            {/each}
          </Table>
          {#if item.access}{@render rights(item)}{/if}
          <h2>Start</h2>
          {#if reason}<p role="status">{reason}{#if type === 'MASTER_DATA' && workflows.forNewStudy(answer).includes(item)}{' '}<a href={model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'studies' })}>Make a study</a>{/if}</p>
          {:else if !may('EDIT')}<p role="status">You do not have the right to start a workflow.</p>
          {:else}
            {const values = $derived(edited ?? workflows.firstValues(item, authorities, oldInputs(item)))}
            {const missing = $derived(workflows.missingInputs(item, values))}
            <form class="context" onsubmit={(event) => { event.preventDefault(); if (!missing && !task.text) start(item, values) }}>
              {#if branches.length > 1}
                <Select size="sm" labelText="Branch" helperText="The steps use its newest saved data." selected={target} on:update={(event) => { branch = event.detail }}>
                  {#each branches as name (name)}<SelectItem value={name} text={versionName(`branch=${name}`, titles)} />{/each}
                </Select>
              {/if}
              <WorkflowInputs {item} {values} {authorities} onchange={(next) => { edited = next }} />
              <Button type="submit" size="small" disabled={Boolean(task.text || missing)}>Start the workflow</Button>
              {#if missing}<span class="reason" role="status">{missing}</span>{/if}
            </form>
          {/if}
        {/if}
        <div class="row">
          {#if may('CONFIGURE')}<Button size="small" kind="tertiary" href={link({ view: 'workflow', group: item.name })}>Edit the workflow</Button>
            {#if typeof item.definition === 'object'}<Button size="small" kind="tertiary" href={link({ view: 'workflow', from: item.name })}>Make a copy</Button>{/if}{/if}
          <Button size="small" kind="tertiary" on:click={() => keep(item)}>Save as a file</Button>
          {#if may('CONFIGURE') && !item.isSupplied}<Button size="small" kind="danger-tertiary" disabled={Boolean(task.text)} on:click={() => { deleting = item; isDeleting = true }}>Delete the workflow …</Button>{/if}
        </div>
      {/if}
    {:else}
      <h1>Workflows</h1>
      <PageParts {selection} />
      {#if task.problem}<Problem error={task.problem} />{/if}
      <div aria-live="polite">
        {#if task.text}<InlineLoading description={`${task.text} …`} />{/if}
        {#each saved as item (item.file)}<InlineNotification kind="success" lowContrast hideCloseButton focusOnOpen={false} title={item.file} subtitle={`The workflow "${workflows.titleOf(item)}" is ready.`} />{/each}
        {#if wrong.length}<InlineNotification kind="error" role="alert" lowContrast hideCloseButton focusOnOpen={false} title={`Not saved: ${wrong.map(({ file }) => file).join(', ')}`} subtitle={`${counted(wrong.flatMap(({ problems }) => problems).length, 'problem')} in the definition. Correct the file and add it again.`} />{/if}
      </div>
      {#if wrong.length}{@render problemTable('Problems in the file', wrong)}{/if}
      <p>{type === 'STUDY' ? 'This dataset is a study. Its workflows can validate the data and calculate with it.' : 'This dataset contains master data. Its workflows can validate the data. A power flow needs a study.'}</p>
      {#if split.own.length}{@render list(`Workflows for ${workflows.TYPES[type].text}`, split.own, type)}
      {:else}<p role="status">This dataset has no workflows for {workflows.TYPES[type].text}.{may('CONFIGURE') ? '' : ' A model administrator can add one.'}</p>{/if}
      {#if may('CONFIGURE')}
        <section>
          <h2>Definitions</h2>
          {#if type === 'MASTER_DATA'}<p>A new study gets a copy of all definitions.</p>{/if}
          <div class="row centered">
            <Button size="small" href={link({ view: 'workflow' })}>New workflow</Button>
            <FilePicker id="workflow-files" label="Add definitions" kind="tertiary" accept=".json,application/json" isActive={!task.text} onchoose={(files) => choose(files, answer)} />
            {#each Object.entries(workflows.TYPES) as [name, { text, example }] (name)}<Button size="small" kind="ghost" on:click={() => save(`${JSON.parse(example).name}.json`, example, 'application/json')}>Example for {text}</Button>{/each}
          </div>
          {#if split.others.length}
            <details bind:open={hasOthers}>
              <summary>{counted(split.others.length, 'workflow')} for {workflows.TYPES[workflows.otherType(type)].text}</summary>
              <p>Only administrators see these workflows here. {type === 'MASTER_DATA' ? 'They start in a study, or together with a new study.' : 'They came with the copy of the master data.'}</p>
              {@render list(`Workflows for ${workflows.TYPES[workflows.otherType(type)].text}`, split.others, type)}
            </details>
          {/if}
        </section>
      {/if}
    {/if}
  {/snippet}
</Loader>

<Modal size="sm" open={waiting.length > 0} modalHeading={waiting.length === 1 ? 'Replace this workflow?' : 'Replace these workflows?'} primaryButtonText="Replace" secondaryButtonText="Keep the present version"
  on:click:button--secondary={() => { waiting = [] }} on:close={() => { waiting = [] }} on:submit={() => { const chosen = waiting; waiting = []; if (chosen.length) add(chosen) }}>
  {#if waiting.some(({ name }) => !supplied.includes(name))}<p>The dataset already contains {waiting.map(({ name }) => name).filter((name) => !supplied.includes(name)).join(', ')}. Runs that exist keep their own copy of the definition. The history keeps the old version.</p>{/if}
  {#if waiting.some(({ name }) => supplied.includes(name))}<p>{waiting.map(({ name }) => name).filter((name) => supplied.includes(name)).join(', ')} is a supplied workflow. The dataset then uses its own definition. If you delete this one, the supplied workflow shows again.</p>{/if}
  {#if waiting.some(({ name }) => approved.includes(name))}<p>The new version cannot run before an administrator approves it. After this approval, open runs of the old version stop.</p>{/if}
</Modal>
<Modal danger size="sm" bind:open={isDeleting} modalHeading="Delete this workflow?" primaryButtonText="Delete the workflow" secondaryButtonText="Keep it"
  on:click:button--secondary={() => { isDeleting = false }} on:submit={() => { isDeleting = false; remove(deleting) }}>
  <p><strong>{deleting ? workflows.titleOf(deleting) : ''}</strong></p>
  <p>Its runs stay. The history keeps the old version.</p>
</Modal>
