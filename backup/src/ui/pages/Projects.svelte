<script>
  import { untrack } from 'svelte'
  import { Button, Checkbox, InlineLoading } from 'carbon-components-svelte'
  import { may } from '../lib/access.js'
  import * as model from '../lib/model.js'
  import { counted } from '../lib/names.js'
  import { CHECKS, STATUSES, TODAY, again, cellOf, contentOf, createProject, groupsOf, isOpen, readLater, readProjects } from '../lib/projects.js'
  import { readAuthor } from '../lib/session.js'
  import { forBranch, forNewProject, handOver, newStudyLink, takeFiles } from '../lib/studies.js'
  import { Task } from '../lib/task.svelte.js'
  import { keep } from '../lib/way.svelte.js'
  import GridProjects from '../parts/GridProjects.svelte'
  import Loader from '../parts/Loader.svelte'
  import Problem from '../parts/Problem.svelte'
  import ProjectForm from '../parts/ProjectForm.svelte'
  import ProjectTimeLine from '../parts/ProjectTimeLine.svelte'
  import Table from '../parts/Table.svelte'
  let { selection, data, navigate, reload } = $props()
  // The tag of the design item is in the file projects.js.
  const hasOld = keep('hasOld', false)
  let isNew = $state(false)
  /** The files for the new project */
  let given = $state.raw(null)
  // [impl->dsn~master-data-later-file~4]
  /** A file for a later date leads to a new project. Its import starts when the project exists. */
  $effect(() => {
    if (selection.mode !== 'new') return
    untrack(() => { isNew = may('EDIT'); given = takeFiles(forNewProject(data.dataset)); navigate({ mode: '' }, true) })
  })
  let date = $state(`${Number(TODAY().slice(0, 4)) + 5}-01-01`)
  const onlyAgreed = keep('onlyAgreed', false)
  let grid = $state.raw(null)
  let turn = $state(0)
  const task = new Task(() => reload(), 'The data changed. Try again.')
  const load = $derived.by(() => {
    void turn
    const { base } = data
    return (signal) => readProjects(base, {}, signal)
  })
  const linkTo = (project) => model.writeSelection({ ...selection, ...model.NO_DETAILS, view: 'project', project: project.id })
  const branches = $derived(data.refs.filter((ref) => ref.type === 'branch' && !ref.name.startsWith('temporary-')).map((ref) => ref.name))
  const create = (step) => task.run('Make the project', async () => {
    const project = await createProject(data.base, step, { author: readAuthor() })
    if (given) handOver(forBranch(data.dataset, project.branch), given.files, given)
    navigate({ ...model.NO_DETAILS, ...given ? { view: 'files', at: `branch=${project.branch}`, into: '' } : { view: 'project', project: project.id } })
    reload()
  })
  const calculate = (event) => {
    event.preventDefault()
    grid = null
    const wanted = { date, agreed: onlyAgreed.value ? '1' : '' }
    return task.run('Calculate the grid', async () => {
      grid = { ...await readLater(data.base, wanted), ...wanted }
    })
  }
  const openGrid = (view) => model.writeSelection(model.atDate({ ...selection, ...model.NO_DETAILS, view }, grid.date, grid.agreed))
</script>

<svelte:head><title>Projects – {selection.dataset} – cimnemom</title></svelte:head>

<h1>Projects</h1>
{#if task.problem}<Problem error={task.problem} />{/if}
<div aria-live="polite">{#if task.text}<InlineLoading description={`${task.text} …`} />{/if}</div>

<Loader {load} title="The projects did not load">
  {#snippet children(views)}
    {const shown = $derived(views.filter(({ project }) => hasOld.value || isOpen(project)))}
    {const facts = $derived([['Type', 'type'], ['Group', 'group'], ['Responsible', 'responsible']].filter(([, name]) => shown.some(({ project }) => project[name])))}
    <div {@attach again(views, () => { turn++ })}>
      {#if data.session.type === 'STUDY'}<p>A study has no projects. Make them in the master data.</p>{:else}
        {#if !views.length}<p>A project is a plan for the grid with a target date. Its changes are in a branch of its own until somebody merges them.</p>{/if}
        {#if may('EDIT') && !isNew}<p><Button size="small" on:click={() => { isNew = true }}>New project</Button></p>{/if}
      {/if}
      {#if isNew}
        <section><h2>New project</h2>
          {#if given}<p>The import of {given.files.length > 2 ? counted(given.files.length, 'file') : given.files.map(({ name }) => name).join(' and ')} starts after you make the project.</p>{/if}
          <ProjectForm others={views.map(({ project }) => project)} {branches} isBusy={Boolean(task.text)} text="Make the project" target={given?.target} send={create} cancel={() => { isNew = false; given = null }} /></section>
      {/if}
      {#if views.some(({ project }) => !isOpen(project))}<div class="filter"><Checkbox labelText="Also closed" bind:checked={hasOld.value} /></div>{/if}
      {#if !shown.length}
        <p role="status">No open projects</p>
      {:else}
        <ProjectTimeLine views={shown} link={linkTo} />
        <h2>All projects</h2>

        <Table label="Projects" columns={['Title', 'Target date', 'Status', ...CHECKS.map(([, text, title]) => ({ text, title })), ...facts.map(([text]) => text)]}>
          {#each groupsOf(shown).flatMap(({ list }) => list) as { project, checks, isChangedAfterAgreement } (project.id)}
            <tr><th scope="row" class="text"><a href={linkTo(project)}>{project.title}</a></th><td>{project.target}</td>
              <td>{STATUSES[project.status]}{#if isChangedAfterAgreement}<br /><span class="outdated">changed later</span>{/if}</td>
              {#each CHECKS as [name] (name)}
                {const cell = $derived(cellOf(checks?.counts, name, checks?.rules))}
                <td>{#if !isOpen(project)}–{:else if checks?.problem}<span class="missing" title={checks.problem}>not possible</span>{:else if !checks?.commit}<span class="quiet">waits</span>{:else}<span class={cell.style}><span aria-hidden="true">{cell.sign}</span> {cell.text}</span>{#if checks.isOld || checks.isWaiting && name === 'PROJECTS'}{' '}<span class="quiet">(waits)</span>{/if}{/if}</td>
              {/each}
              {#each facts as [, name] (name)}<td class="text">{project[name] ?? ''}</td>{/each}</tr>
          {/each}
        </Table>
        {#if shown.some(({ checks }) => checks?.isLimited)}<p class="quiet">The numbers do not include data that you cannot read.</p>{/if}
      {/if}
      {#if views.some(({ project }) => isOpen(project))}
        <section>
          <h2>Future grid</h2>
          <p>main and all projects up to this date</p>
          <form class="row" onsubmit={calculate}>
            <div class="bx--form-item"><label class="bx--label" for="grid-date">Date</label><input class="bx--text-input bx--text-input--sm" id="grid-date" type="date" required bind:value={date} /></div>
            <Checkbox labelText="Only agreed projects" bind:checked={onlyAgreed.value} />
            <Button type="submit" size="small" disabled={Boolean(task.text) || !date}>Calculate</Button>
          </form>
          {#if grid}
            <div class="tile" role="status" aria-label="Result">
              <h3>The grid of {grid.date} contains {counted(grid.projects.length, 'project')}</h3>
              {#if !grid.projects.length && !grid.leftOut.length}<p>No project is ready before this date.</p>{/if}
              <GridProjects content={contentOf(grid, views, grid.date)} {selection} />
              <p><a href={openGrid('structure')}>Open the grid structure</a>{' '}<a href={openGrid('objects')}>Open the data</a>{' '}<a href={openGrid('validation')}>Validate it</a>{#if may('EDIT') && grid.date > TODAY()}{' '}<a href={newStudyLink(model.atDate(selection, grid.date, grid.agreed))}>Make a study</a>{/if}</p>
            </div>
          {/if}
        </section>
      {/if}
    </div>
  {/snippet}
</Loader>
